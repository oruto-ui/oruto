package org.glavo.oruto.platform.sdl3.internal;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.nativeinput.controller.*;
import org.jetbrains.annotations.Unmodifiable;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.nativeinput.input.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

import static org.glavo.oruto.spi.controller.GamepadButton.*;

/// Event-driven SDL gamepads with lazy subsystem acquisition.
@NotNullByDefault
public final class SDL3Controllers implements ControllerCapability, AutoCloseable {
    /// Native handle and normalized state.
    @NotNullByDefault
    private record Pad(MemorySegment handle, ControllerInfo info, ControllerTransitions transitions) {}

    /// Buttons indexed by SDL_GamepadButton.
    private static final GamepadButton @Unmodifiable [] BUTTONS = {
            SOUTH, EAST, WEST, NORTH, BACK, GUIDE, START, LEFT_STICK, RIGHT_STICK, LEFT_SHOULDER, RIGHT_SHOULDER,
            DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT, MISC1, PADDLE1, PADDLE3, PADDLE2, PADDLE4
    };
    /// SDL and SPI use the same axis order.
    private static final GamepadAxis @Unmodifiable [] AXES = GamepadAxis.values();
    /// Video-thread owner.
    private final SDL3PlatformHost host;
    /// SDL library.
    private final SDL3Bindings sdl;
    /// Open devices by instance ID.
    private final Map<Long, Pad> devices = new LinkedHashMap<>();
    /// Current event receiver.
    private @Nullable ControllerListener listener;
    /// Whether the gamepad subsystem was acquired.
    private boolean initialized;

    /// Defers device enumeration until requested.
    SDL3Controllers(SDL3PlatformHost host) {
        this.host = host;
        sdl = host.sdl;
    }

    /// Maps known SDL physical buttons.
    public static @Nullable GamepadButton button(int index) {
        return index >= 0 && index < BUTTONS.length ? BUTTONS[index] : null;
    }

    /// Preserves asymmetric signed stick endpoints and nonnegative triggers.
    public static float axis(int index, short value) {
        if (index >= 4) return Math.max(0, value) / 32767f;
        return value / (value < 0 ? 32768f : 32767f);
    }

    /// Quantizes a motor request to an unsigned 16-bit intensity.
    public static int strength(float value, int duration) {
        return Math.round(ControllerCapability.strength(value, duration) * 65535);
    }

    /// Starts SDL gamepad event delivery and enumerates existing devices once.
    private void initialize() {
        host.checkOpen();
        if (initialized || !sdl.initSubSystem(INIT_GAMEPAD)) return;
        initialized = true;
        try (var a = Arena.ofConfined()) {
            var count = a.allocate(JAVA_INT);
            var ids = sdl.getGamepads(count);
            if (ids.address() == 0) return;
            try {
                int n = count.get(JAVA_INT, 0);
                var list = ids.reinterpret(n * 4L);
                for (int i = 0; i < n; i++) add(list.getAtIndex(JAVA_INT, i));
            } finally {
                sdl.free(ids);
            }
        }
    }

    /// Opens a new instance, ignoring duplicate hotplug notifications.
    private void add(int instance) {
        if (devices.containsKey(Integer.toUnsignedLong(instance))) return;
        var pad = sdl.openGamepad(instance);
        if (pad.address() == 0) return;
        long id = Integer.toUnsignedLong(sdl.getGamepadID(pad));
        try (var a = Arena.ofConfined()) {
            String name = SDL3Bindings.string(sdl.getGamepadName(pad));
            int vendor = Short.toUnsignedInt(sdl.getGamepadVendor(pad));
            int product = Short.toUnsignedInt(sdl.getGamepadProduct(pad));
            var glyphs = switch (sdl.getGamepadType(pad)) {
                case 2, 3 -> ControllerGlyphStyle.XBOX;
                case 4, 5, 6 -> ControllerGlyphStyle.PLAYSTATION;
                case 7, 8, 9, 10 -> ControllerGlyphStyle.NINTENDO;
                default -> ControllerGlyphStyle.infer(vendor, product, name, false);
            };
            int props = sdl.getGamepadProperties(pad);
            var info = new ControllerInfo(id, name, vendor, product, "", ControllerKind.GAMEPAD, glyphs,
                    sdl.getBooleanProperty(props, a.allocateFrom("SDL.joystick.cap.rumble"), false),
                    sdl.getBooleanProperty(props, a.allocateFrom("SDL.joystick.cap.trigger_rumble"), false),
                    false, -1, false, "sdl3");
            devices.put(id, new Pad(pad, info, new ControllerTransitions(id)));
        } catch (Throwable ex) {
            sdl.closeGamepad(pad);
            throw ex;
        }
        if (listener != null) listener.onConnected(devices.get(id).info);
    }

    /// Handles native hotplug, button and axis events.
    void dispatch(int type, MemorySegment event, long time) {
        if (!initialized) return;
        int instance = event.get(JAVA_INT, 16);
        long id = Integer.toUnsignedLong(instance);
        if (type == EVENT_GAMEPAD_ADDED) {
            add(instance);
            return;
        }
        @Nullable Pad pad = devices.get(id);
        if (pad == null) return;
        if (type == EVENT_GAMEPAD_REMOVED) {
            devices.remove(id);
            sdl.closeGamepad(pad.handle);
            if (listener != null) listener.onDisconnected(id);
        } else if (listener != null) {
            int index = Byte.toUnsignedInt(event.get(JAVA_BYTE, 20));
            if (type == EVENT_GAMEPAD_AXIS_MOTION) {
                if (index < AXES.length) pad.transitions.axis(AXES[index],
                        axis(index, event.get(JAVA_SHORT, 24)), time, listener);
            } else {
                @Nullable GamepadButton key = button(index);
                if (key != null) pad.transitions.button(key, type == EVENT_GAMEPAD_BUTTON_DOWN, time, listener);
            }
        }
    }

    /// Returns a stable device snapshot.
    @Override public @Unmodifiable List<ControllerInfo> connectedControllers() {
        initialize();
        return devices.values().stream().map(Pad::info).toList();
    }

    /// Detaching the listener stops motors and releases subsystem ownership.
    @Override public void setListener(@Nullable ControllerListener listener) {
        if (listener == null) {
            close();
            return;
        }
        initialize();
        this.listener = listener;
    }

    /// Controls the low and high frequency motors.
    @Override public boolean setRumble(long id, float low, float high, int duration) {
        host.checkOpen();
        short l = (short) strength(low, duration), h = (short) strength(high, duration);
        @Nullable Pad pad = devices.get(id);
        return pad != null && sdl.rumbleGamepad(pad.handle, l, h, duration);
    }

    /// Controls independent trigger motors.
    @Override public boolean setTriggerRumble(long id, float left, float right, int duration) {
        host.checkOpen();
        short l = (short) strength(left, duration), r = (short) strength(right, duration);
        @Nullable Pad pad = devices.get(id);
        return pad != null && sdl.rumbleGamepadTriggers(pad.handle, l, r, duration);
    }

    /// Closes devices before releasing SDL gamepad services.
    @Override public void close() {
        host.loop.checkThread();
        listener = null;
        if (!initialized) return;
        for (var pad : devices.values()) {
            sdl.rumbleGamepad(pad.handle, (short) 0, (short) 0, 0);
            sdl.rumbleGamepadTriggers(pad.handle, (short) 0, (short) 0, 0);
            sdl.closeGamepad(pad.handle);
        }
        devices.clear();
        sdl.quitSubSystem(INIT_GAMEPAD);
        initialized = false;
    }
}
