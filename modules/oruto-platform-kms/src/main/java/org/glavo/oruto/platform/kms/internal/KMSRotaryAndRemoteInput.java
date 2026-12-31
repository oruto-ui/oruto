package org.glavo.oruto.platform.kms.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.ControllerTransitions;
import org.glavo.oruto.spi.controller.GameControllerDb;
import org.glavo.oruto.spi.controller.LinuxEvdevGamepadMapper;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// Pure-Java FFM Linux {@code evdev} reader for gamepads, rotary encoders ({@code REL_DIAL}), and
/// IR/Bluetooth remote controls, integrated into the KMS non-blocking {@code poll} loop.
@NotNullByDefault
public final class KMSRotaryAndRemoteInput implements ControllerCapability, AutoCloseable {
    /// Linux {@code EV_SYN}.
    public static final int EV_SYN = 0x00;
    /// Linux {@code EV_KEY}.
    public static final int EV_KEY = 0x01;
    /// Linux {@code EV_REL}.
    public static final int EV_REL = 0x02;
    /// Linux {@code EV_ABS}.
    public static final int EV_ABS = 0x03;
    /// Linux {@code SYN_REPORT}.
    public static final int SYN_REPORT = 0x00;
    /// Linux {@code REL_DIAL}.
    public static final int REL_DIAL = 0x07;
    /// Linux {@code EVIOCGID} ioctl request.
    private static final long EVIOCGID = 0x80084502L;
    /// Linux {@code EVIOCGNAME(256)} ioctl request.
    private static final long EVIOCGNAME_256 = 0x81004506L;

    /// Linux key codes mapped to semantic remote navigation intents.
    public static final int KEY_ESC = 1;
    /// Linux {@code KEY_ENTER}.
    public static final int KEY_ENTER = 28;
    /// Linux {@code KEY_UP}.
    public static final int KEY_UP = 103;
    /// Linux {@code KEY_LEFT}.
    public static final int KEY_LEFT = 105;
    /// Linux {@code KEY_RIGHT}.
    public static final int KEY_RIGHT = 106;
    /// Linux {@code KEY_DOWN}.
    public static final int KEY_DOWN = 108;
    /// Linux {@code KEY_MENU}.
    public static final int KEY_MENU = 139;
    /// Linux {@code KEY_BACK}.
    public static final int KEY_BACK = 158;
    /// Linux {@code BTN_0}.
    public static final int BTN_0 = 256;
    /// Linux {@code KEY_OK}.
    public static final int KEY_OK = 352;
    /// Linux {@code KEY_SELECT}.
    public static final int KEY_SELECT = 353;
    /// Linux {@code KEY_CHANNELUP}.
    public static final int KEY_CHANNELUP = 402;
    /// Linux {@code KEY_CHANNELDOWN}.
    public static final int KEY_CHANNELDOWN = 403;

    /// Decoded Linux {@code struct input_event}.
    @NotNullByDefault
    public record RawInputEvent(int type, int code, int value, long timestampNanos) {}

    /// Tracked open evdev node backing one gamepad, rotary encoder, or remote control.
    @NotNullByDefault
    private static final class EvdevDevice {
        /// Device descriptor.
        final ControllerInfo info;
        /// Open evdev descriptor, or `-1` in synthetic unit-test mode.
        final int fd;
        /// Optional gamepad mapper for {@link ControllerKind#GAMEPAD} nodes.
        final @Nullable LinuxEvdevGamepadMapper gamepadMapper;
        /// Transition deduplicator for gamepad reports.
        final @Nullable ControllerTransitions transitions;
        /// Calibrated minimum values for {@code EV_ABS} axes.
        final int[] absMin = new int[64];
        /// Calibrated maximum values for {@code EV_ABS} axes.
        final int[] absMax = new int[64];
        /// Previous rotary timestamp for velocity estimation.
        long lastRotaryNanos = Long.MIN_VALUE;

        /// Creates a device record.
        EvdevDevice(ControllerInfo info, int fd, @Nullable LinuxEvdevGamepadMapper gamepadMapper) {
            this.info = info;
            this.fd = fd;
            this.gamepadMapper = gamepadMapper;
            this.transitions = gamepadMapper == null ? null : new ControllerTransitions(info.id());
        }
    }

    /// Monotonic controller ID generator.
    private final AtomicLong nextId = new AtomicLong(1L);
    /// Active devices keyed by evdev node name (`eventN`).
    private final Map<String, EvdevDevice> byNode = new LinkedHashMap<>();
    /// Active devices keyed by assigned controller ID.
    private final Map<Long, EvdevDevice> byId = new HashMap<>();
    /// Optional restricted device opener (null in headless unit tests).
    private final @Nullable KMSSession session;
    /// Scratch buffer for non-blocking `read()`.
    private final @Nullable MemorySegment readBuffer;
    /// Active downstream listener.
    private @Nullable ControllerListener listener;

    /// Creates a live KMS gamepad/rotary/remote input capability backed by {@code session}.
    KMSRotaryAndRemoteInput(Arena arena, KMSSession session) {
        this.session = session;
        this.readBuffer = arena.allocate(24L * 32L, 8L);
    }

    /// Creates a headless instance for deterministic unit testing of event decoding and hotplug.
    public KMSRotaryAndRemoteInput() {
        this.session = null;
        this.readBuffer = null;
    }

    /// Classifies an {@code evdev} node based on advertised capability bits.
    public static @Nullable ControllerKind classifyDevice(boolean hasRelDial, boolean hasRemoteKeys,
                                                         boolean isFullKeyboard) {
        return classifyDevice(hasRelDial, false, hasRemoteKeys, isFullKeyboard);
    }

    /// Classifies an {@code evdev} node across rotary encoders, gamepads, and remote controls.
    public static @Nullable ControllerKind classifyDevice(boolean hasRelDial, boolean hasGamepadButtons,
                                                         boolean hasRemoteKeys, boolean isFullKeyboard) {
        if (hasGamepadButtons) return ControllerKind.GAMEPAD;
        if (hasRelDial) return ControllerKind.ROTARY;
        if (hasRemoteKeys && !isFullKeyboard) return ControllerKind.REMOTE;
        return null;
    }

    /// Maps an {@code evdev} key/button code to a semantic {@link UINavigationAction}.
    public static @Nullable UINavigationAction mapRemoteKey(int evdevCode) {
        return switch (evdevCode) {
            case BTN_0, KEY_OK, KEY_SELECT, KEY_ENTER -> UINavigationAction.CONFIRM;
            case KEY_BACK, KEY_ESC -> UINavigationAction.CANCEL;
            case KEY_UP -> UINavigationAction.UP;
            case KEY_DOWN -> UINavigationAction.DOWN;
            case KEY_LEFT -> UINavigationAction.LEFT;
            case KEY_RIGHT -> UINavigationAction.RIGHT;
            case KEY_CHANNELUP -> UINavigationAction.PAGE_NEXT;
            case KEY_CHANNELDOWN -> UINavigationAction.PAGE_PREV;
            case KEY_MENU -> UINavigationAction.MENU;
            default -> null;
        };
    }

    /// Decodes a single Linux {@code struct input_event} (24 bytes on 64-bit, 16 bytes on 32-bit),
    /// stamping it in the monotonic {@link System#nanoTime()} domain instead of kernel {@code CLOCK_REALTIME}.
    public static @Nullable RawInputEvent parseInputEvent(MemorySegment segment, boolean sixtyFourBit) {
        return parseInputEvent(segment, sixtyFourBit, System.nanoTime());
    }

    /// Decodes a single Linux {@code struct input_event} with an explicit monotonic timestamp.
    public static @Nullable RawInputEvent parseInputEvent(MemorySegment segment, boolean sixtyFourBit,
                                                          long monotonicTimestampNanos) {
        long size = sixtyFourBit ? 24L : 16L;
        if (segment.byteSize() < size) return null;
        int type;
        int code;
        int value;
        if (sixtyFourBit) {
            type = Short.toUnsignedInt(segment.get(JAVA_SHORT_UNALIGNED, 16L));
            code = Short.toUnsignedInt(segment.get(JAVA_SHORT_UNALIGNED, 18L));
            value = segment.get(JAVA_INT_UNALIGNED, 20L);
        } else {
            type = Short.toUnsignedInt(segment.get(JAVA_SHORT_UNALIGNED, 8L));
            code = Short.toUnsignedInt(segment.get(JAVA_SHORT_UNALIGNED, 10L));
            value = segment.get(JAVA_INT_UNALIGNED, 12L);
        }
        return new RawInputEvent(type, code, value, monotonicTimestampNanos);
    }

    /// Registers a synthetic or probed rotary/remote device node (used by hotplug and unit tests).
    public ControllerInfo registerDevice(String nodeName, String name, int vendorId, int productId,
                                         ControllerKind kind, int fd) {
        detachNode(nodeName);
        long id = nextId.getAndIncrement();
        var info = new ControllerInfo(id, name, vendorId, productId,
                Integer.toHexString(vendorId) + ":" + Integer.toHexString(productId),
                kind, ControllerGlyphStyle.infer(vendorId, productId, name, false),
                false, false, false, -1, false, "kms-evdev");
        var dev = new EvdevDevice(info, fd, null);
        byNode.put(nodeName, dev);
        byId.put(id, dev);
        if (listener != null) listener.onConnected(info);
        return info;
    }

    /// Registers a gamepad device backed by the shared pure-Java {@link LinuxEvdevGamepadMapper}.
    public ControllerInfo registerGamepadDevice(String nodeName, String name, int busType, int vendorId,
                                                int productId, int version, byte[] keyBits, byte[] absBits,
                                                int fd) {
        detachNode(nodeName);
        long id = nextId.getAndIncrement();
        var guid = GameControllerDb.sdlGuid(busType, vendorId, productId, version);
        var info = new ControllerInfo(id, name, vendorId, productId, guid,
                ControllerKind.GAMEPAD, ControllerGlyphStyle.infer(vendorId, productId, name, false),
                false, false, false, -1, false, "kms-evdev");
        var mapper = new LinuxEvdevGamepadMapper(busType, vendorId, productId, version, keyBits, absBits);
        var dev = new EvdevDevice(info, fd, mapper);
        byNode.put(nodeName, dev);
        byId.put(id, dev);
        if (listener != null) listener.onConnected(info);
        return info;
    }

    /// Sets calibration limits for one {@code EV_ABS} axis on a registered gamepad node.
    public void calibrateAxis(String nodeName, int axisCode, int min, int max) {
        @Nullable var dev = byNode.get(nodeName);
        if (dev == null || axisCode < 0 || axisCode >= dev.absMin.length) return;
        dev.absMin[axisCode] = min;
        dev.absMax[axisCode] = max;
    }

    /// Handles hotplug arrival notifications from {@link KMSInput}.
    void onNodeAdded(String nodeName) {
        if (session == null || byNode.containsKey(nodeName)) return;
        try (var local = Arena.ofConfined()) {
            int fd = session.openDevice(local.allocateFrom("/dev/input/" + nodeName),
                    session.os.nonblock | session.os.cloexec);
            if (fd < 0) return;
            // Probe capability bits via EVIOCGBIT (0x80084520 for EV_SYN bitmask, 8 bytes).
            var evBits = local.allocate(8L);
            if (KMSCall.ioctl.result(fd, 0x80084520L, evBits) < 0) {
                session.release(fd);
                return;
            }
            long types = evBits.get(JAVA_LONG_UNALIGNED, 0L);
            boolean hasRel = (types & (1L << EV_REL)) != 0;
            boolean hasKey = (types & (1L << EV_KEY)) != 0;
            boolean hasAbs = (types & (1L << EV_ABS)) != 0;
            boolean hasRelDial = false;
            if (hasRel) {
                var relBits = local.allocate(8L);
                if (KMSCall.ioctl.result(fd, 0x80084522L, relBits) >= 0) {
                    hasRelDial = (relBits.get(JAVA_LONG_UNALIGNED, 0L) & (1L << REL_DIAL)) != 0;
                }
            }
            byte[] keyBytes = new byte[96];
            boolean hasRemoteKeys = false;
            boolean isFullKeyboard = false;
            boolean hasGamepadButtons = false;
            if (hasKey) {
                var keyBits = local.allocate(96L);
                if (KMSCall.ioctl.result(fd, 0x80604521L, keyBits) >= 0) {
                    keyBytes = keyBits.toArray(JAVA_BYTE);
                    hasGamepadButtons = LinuxEvdevGamepadMapper.isGamepadOrJoystick(
                            evBits.toArray(JAVA_BYTE), keyBytes);
                    hasRemoteKeys = testBit(keyBits, KEY_OK) || testBit(keyBits, KEY_SELECT)
                            || testBit(keyBits, KEY_BACK) || testBit(keyBits, KEY_MENU)
                            || testBit(keyBits, KEY_CHANNELUP) || testBit(keyBits, KEY_CHANNELDOWN);
                    // Desktop keyboards advertise full alphabetic rows (e.g., KEY_Q..KEY_P = 16..25).
                    isFullKeyboard = testBit(keyBits, 16) && testBit(keyBits, 17) && testBit(keyBits, 18)
                            && testBit(keyBits, 30) && testBit(keyBits, 44);
                }
            }
            @Nullable ControllerKind kind = classifyDevice(hasRelDial, hasGamepadButtons, hasRemoteKeys, isFullKeyboard);
            if (kind == null) {
                session.release(fd);
                return;
            }
            if (kind == ControllerKind.GAMEPAD) {
                byte[] absBytes = new byte[8];
                if (hasAbs) {
                    var absBits = local.allocate(8L);
                    if (KMSCall.ioctl.result(fd, 0x80084523L, absBits) >= 0) {
                        absBytes = absBits.toArray(JAVA_BYTE);
                    }
                }
                int busType = 0;
                int vendorId = 0;
                int productId = 0;
                int version = 0;
                var idData = local.allocate(8L, 2L);
                if (KMSCall.ioctl.result(fd, EVIOCGID, idData) >= 0) {
                    busType = Short.toUnsignedInt(idData.get(JAVA_SHORT_UNALIGNED, 0L));
                    vendorId = Short.toUnsignedInt(idData.get(JAVA_SHORT_UNALIGNED, 2L));
                    productId = Short.toUnsignedInt(idData.get(JAVA_SHORT_UNALIGNED, 4L));
                    version = Short.toUnsignedInt(idData.get(JAVA_SHORT_UNALIGNED, 6L));
                }
                String label = nodeName;
                var nameBuf = local.allocate(257L);
                if (KMSCall.ioctl.result(fd, EVIOCGNAME_256, nameBuf) >= 0) {
                    String decoded = nameBuf.getString(0L);
                    if (!decoded.isEmpty()) label = decoded;
                }
                registerGamepadDevice(nodeName, label, busType, vendorId, productId, version,
                        keyBytes, absBytes, fd);
                var dev = byNode.get(nodeName);
                if (dev != null && dev.gamepadMapper != null) {
                    var absInfo = local.allocate(24L, 4L);
                    for (int axis = 0; axis < 64; axis++) {
                        if (!LinuxEvdevGamepadMapper.testBit(absBytes, axis)) continue;
                        if (KMSCall.ioctl.result(fd, 0x80184540L + axis, absInfo) >= 0) {
                            int value = absInfo.get(JAVA_INT_UNALIGNED, 0L);
                            int min = absInfo.get(JAVA_INT_UNALIGNED, 4L);
                            int max = absInfo.get(JAVA_INT_UNALIGNED, 8L);
                            dev.absMin[axis] = min;
                            dev.absMax[axis] = max;
                            dev.gamepadMapper.absolute(axis, value, min, max);
                        }
                    }
                }
                return;
            }
            registerDevice(nodeName, nodeName, 0, 0, kind, fd);
        } catch (RuntimeException ignored) {
            // Unreadable or unsupported evdev nodes are skipped gracefully.
        }
    }

    /// Tests a single bit in a little-endian {@code ioctl} bitfield.
    private static boolean testBit(MemorySegment bits, int bit) {
        int byteIdx = bit >>> 3;
        if (byteIdx >= bits.byteSize()) return false;
        return (bits.get(JAVA_BYTE, byteIdx) & (1 << (bit & 7))) != 0;
    }

    /// Removes a disconnected device node and releases its descriptor when owned.
    public void detachNode(String nodeName) {
        @Nullable var dev = byNode.remove(nodeName);
        if (dev == null) return;
        byId.remove(dev.info.id());
        if (session != null && dev.fd >= 0) {
            session.release(dev.fd);
        }
        if (listener != null) listener.onDisconnected(dev.info.id());
    }

    /// Processes a single decoded {@code evdev} event for {@code nodeName}.
    public void dispatchEvent(String nodeName, RawInputEvent event) {
        @Nullable var dev = byNode.get(nodeName);
        if (dev == null || listener == null) return;
        if (dev.gamepadMapper != null && dev.transitions != null) {
            if (event.type() == EV_KEY) {
                dev.gamepadMapper.key(event.code(), event.value() != 0);
            } else if (event.type() == EV_ABS && event.code() >= 0 && event.code() < dev.absMin.length) {
                dev.gamepadMapper.absolute(event.code(), event.value(),
                        dev.absMin[event.code()], dev.absMax[event.code()]);
            } else if (event.type() == EV_SYN && event.code() == SYN_REPORT) {
                dev.gamepadMapper.report(dev.transitions, event.timestampNanos(), listener);
            }
            return;
        }
        if (event.type() == EV_REL && event.code() == REL_DIAL && event.value() != 0) {
            float velocity = 0f;
            if (dev.lastRotaryNanos != Long.MIN_VALUE && event.timestampNanos() > dev.lastRotaryNanos) {
                float dtSec = (event.timestampNanos() - dev.lastRotaryNanos) / 1_000_000_000f;
                if (dtSec > 0f && dtSec < 1f) velocity = event.value() / dtSec;
            }
            dev.lastRotaryNanos = event.timestampNanos();
            listener.onRotaryDelta(dev.info.id(), event.value(), velocity, event.timestampNanos());
        } else if (event.type() == EV_KEY && event.value() != 0) {
            @Nullable var action = mapRemoteKey(event.code());
            if (action != null) {
                listener.onNavigationAction(dev.info.id(), action, event.value() == 2, event.timestampNanos());
            }
        }
    }

    /// Returns currently open evdev descriptors for integration into the KMS poll set.
    int[] pollFds() {
        if (listener == null || byNode.isEmpty()) return new int[0];
        var fds = new ArrayList<Integer>(byNode.size());
        for (var dev : byNode.values()) {
            if (dev.fd >= 0) fds.add(dev.fd);
        }
        return fds.stream().mapToInt(Integer::intValue).toArray();
    }

    /// Drains pending non-blocking events across all open gamepad, rotary, and remote descriptors.
    void pollReady() {
        if (readBuffer == null || listener == null) return;
        boolean sixtyFour = ValueLayout.ADDRESS.byteSize() == 8L;
        long eventSize = sixtyFour ? 24L : 16L;
        for (var entry : List.copyOf(byNode.entrySet())) {
            var dev = entry.getValue();
            if (dev.fd < 0) continue;
            while (true) {
                long n = KMSCall.read.length(dev.fd, readBuffer, readBuffer.byteSize());
                if (n <= 0) break;
                long now = System.nanoTime();
                for (long off = 0; off + eventSize <= n; off += eventSize) {
                    @Nullable var ev = parseInputEvent(readBuffer.asSlice(off, eventSize), sixtyFour, now);
                    if (ev != null) dispatchEvent(entry.getKey(), ev);
                }
            }
        }
    }

    @Override
    public @Unmodifiable List<ControllerInfo> connectedControllers() {
        var list = new ArrayList<ControllerInfo>(byNode.size());
        for (var dev : byNode.values()) list.add(dev.info);
        return List.copyOf(list);
    }

    @Override
    public void setListener(@Nullable ControllerListener next) {
        listener = next;
    }

    @Override
    public boolean setRumble(long controllerId, float lowFrequency, float highFrequency, int durationMillis) {
        ControllerCapability.strength(lowFrequency, durationMillis);
        ControllerCapability.strength(highFrequency, durationMillis);
        return false;
    }

    @Override
    public void close() {
        for (var node : List.copyOf(byNode.keySet())) {
            detachNode(node);
        }
        listener = null;
    }
}
