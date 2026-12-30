package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.win32.abi.WindowsABI;
import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.host.*;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.oruto.platform.win32.internal.Call.*;

/// Per-monitor logical extents anchored at the primary display.
@NotNullByDefault
public final class Win32Displays implements DisplayTopologyCapability {
    /// Last complete snapshot.
    private @Unmodifiable List<DisplayInfo> current = List.of();
    /// Pending enumeration.
    private final List<DisplayInfo> pending = new ArrayList<>();
    /// Cached ClearType base orientation sampled once per refresh.
    private DisplaySubpixelOrder clearTypeBase = DisplaySubpixelOrder.UNKNOWN;
    /// Cached per-device advanced color and SDR white-level probe results for the active refresh.
    private Map<String, ColorProbe> colorProbes = Map.of();
    /// Failure caught at the callback boundary.
    private @Nullable Throwable failure;
    /// Platform-thread subscriber.
    private @Nullable Runnable listener;

    /// Parsed per-target Windows DisplayConfig color capabilities.
    @NotNullByDefault
    public record ColorProbe(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits) {
        /// Standard SDR fallback when DisplayConfig is unavailable or reports SDR.
        public static final ColorProbe SDR = new ColorProbe(
                DisplayColorSpace.SRGB, 1f, Color.REFERENCE_SDR_WHITE_NITS);
    }

    /// Initializes lazily, including on private window stations.
    @Override public @Unmodifiable List<DisplayInfo> displays() {
        if (current.isEmpty()) refresh();
        return current;
    }

    /// Replaces the observer.
    @Override public void setListener(@Nullable Runnable listener) { this.listener = listener; }

    /// Refreshes on display changes.
    @SuppressWarnings("restricted")
    void refresh() {
        pending.clear();
        failure = null;
        clearTypeBase = queryClearTypeBase();
        colorProbes = queryColorProbes();
        try (var arena = Arena.ofConfined()) {
            // Keep the callback signature constant so Native Image can resolve the target at build time.
            var callback = MethodHandles.lookup().findVirtual(Win32Displays.class, "monitor",
                    MethodType.methodType(int.class, MemorySegment.class, MemorySegment.class, MemorySegment.class, long.class));
            var stub = Linker.nativeLinker().upcallStub(MethodHandles.explicitCastArguments(
                    callback.bindTo(this), MONITOR.toMethodType()), MONITOR, arena, WindowsABI.options());
            if (EnumDisplayMonitors.number(NULL, NULL, stub, 0L) == 0)
                throw new IllegalStateException("Monitor enumeration failed", failure);
        } catch (NoSuchMethodException | IllegalAccessException error) {
            throw new AssertionError(error);
        }
        pending.sort(Comparator.comparing(DisplayInfo::primary).reversed());
        if (!pending.isEmpty()) {
            boolean[] placed = new boolean[pending.size()];
            placed[0] = true;
            var queue = new ArrayDeque<Integer>();
            queue.add(0);
            while (!queue.isEmpty()) {
                var base = pending.get(queue.removeFirst());
                var bp = base.physicalBounds();
                var bl = base.logicalBounds();
                for (int j = 1; j < pending.size(); j++) {
                    if (placed[j]) continue;
                    var d = pending.get(j);
                    var r = d.physicalBounds();
                    float s = d.scaleFactor();
                    var b = d.logicalBounds();
                    var a = d.logicalWorkArea();
                    boolean overlapY = r.y() < bp.y() + bp.height() && bp.y() < r.y() + r.height();
                    boolean overlapX = r.x() < bp.x() + bp.width() && bp.x() < r.x() + r.width();
                    float x, y;
                    if (overlapY && r.x() == bp.x() + bp.width()) {
                        x = bl.x() + bl.width();
                        y = bl.y() + (r.y() - bp.y()) / s;
                    } else if (overlapY && bp.x() == r.x() + r.width()) {
                        x = bl.x() - b.width();
                        y = bl.y() + (r.y() - bp.y()) / s;
                    } else if (overlapX && r.y() == bp.y() + bp.height()) {
                        x = bl.x() + (r.x() - bp.x()) / s;
                        y = bl.y() + bl.height();
                    } else if (overlapX && bp.y() == r.y() + r.height()) {
                        x = bl.x() + (r.x() - bp.x()) / s;
                        y = bl.y() - b.height();
                    } else {
                        continue;
                    }
                    pending.set(j, new DisplayInfo(d.displayId(), d.name(), false, new Rect(x, y, b.width(), b.height()),
                            new Rect(x + a.x() - b.x(), y + a.y() - b.y(), a.width(), a.height()), r, s, d.capabilities()));
                    placed[j] = true;
                    queue.add(j);
                }
            }
            var main = pending.getFirst();
            for (int i = 1; i < pending.size(); i++) {
                if (placed[i]) continue;
                var d = pending.get(i);
                var r = d.physicalBounds();
                float x = r.x() >= main.physicalBounds().width() ? main.logicalBounds().width()
                        + (r.x() - main.physicalBounds().width()) / d.scaleFactor() : d.logicalBounds().x();
                float y = r.y() >= main.physicalBounds().height() ? main.logicalBounds().height()
                        + (r.y() - main.physicalBounds().height()) / d.scaleFactor() : d.logicalBounds().y();
                var b = d.logicalBounds();
                var a = d.logicalWorkArea();
                pending.set(i, new DisplayInfo(d.displayId(), d.name(), false, new Rect(x, y, b.width(), b.height()),
                        new Rect(x + a.x() - b.x(), y + a.y() - b.y(), a.width(), a.height()), r, d.scaleFactor(), d.capabilities()));
            }
        }
        if (current.equals(pending)) return;
        current = List.copyOf(pending);
        if (listener != null) listener.run();
    }

    /// Collects MONITORINFOEXW without unwinding across native frames.
    private int monitor(MemorySegment handle, MemorySegment dc, MemorySegment area, long data) {
        try (var arena = Arena.ofConfined()) {
            var info = arena.allocate(104, 4);
            info.set(JAVA_INT, 0, 104);
            GetMonitorInfoW.check(handle, info);
            float scale = Win32DPI.monitor(handle, arena, 0) / 96f;
            var bounds = rect(info, 4);
            var capabilities = queryCapabilities(info.asSlice(40, 64),
                    info.getString(40, StandardCharsets.UTF_16LE), clearTypeBase, colorProbes, arena);
            pending.add(new DisplayInfo(handle.address(), info.getString(40, StandardCharsets.UTF_16LE),
                    (info.get(JAVA_INT, 36)&1) != 0, logical(bounds, scale), logical(rect(info, 20), scale),
                    bounds, scale, capabilities));
            return 1;
        } catch (Throwable error) {
            failure = error;
            return 0;
        }
    }

    /// Queries system-wide ClearType enablement and horizontal subpixel orientation.
    private static DisplaySubpixelOrder queryClearTypeBase() {
        try (var arena = Arena.ofConfined()) {
            var value = arena.allocate(JAVA_INT);
            if (SystemParametersInfoW.number(0x004A, 0, value, 0) == 0 || value.get(JAVA_INT, 0) == 0) {
                return DisplaySubpixelOrder.NONE;
            }
            if (SystemParametersInfoW.number(0x200A, 0, value, 0) == 0 || value.get(JAVA_INT, 0) != 2) {
                return DisplaySubpixelOrder.NONE;
            }
            if (SystemParametersInfoW.number(0x2012, 0, value, 0) == 0) {
                return DisplaySubpixelOrder.UNKNOWN;
            }
            return switch (value.get(JAVA_INT, 0)) {
                case 0 -> DisplaySubpixelOrder.BGR_HORIZONTAL;
                case 1 -> DisplaySubpixelOrder.RGB_HORIZONTAL;
                default -> DisplaySubpixelOrder.UNKNOWN;
            };
        } catch (RuntimeException ignored) {
            return DisplaySubpixelOrder.UNKNOWN;
        }
    }

    /// Parses CCD advanced color info bitfield and SDR white-level value into normalized capabilities.
    public static ColorProbe interpretAdvancedColor(int advancedColorBits, int sdrWhiteLevelRaw) {
        boolean advancedColorEnabled = (advancedColorBits & 0x2) != 0;
        boolean wideColorEnforced = (advancedColorBits & 0x4) != 0;
        float sdrWhiteNits = sdrWhiteLevelRaw > 0
                ? Math.clamp(sdrWhiteLevelRaw * 80.0f / 1000.0f, 80.0f, 480.0f)
                : Color.REFERENCE_SDR_WHITE_NITS;
        if (advancedColorEnabled) {
            return new ColorProbe(DisplayColorSpace.EXTENDED_LINEAR_SRGB,
                    Math.max(1.5f, 400.0f / sdrWhiteNits), sdrWhiteNits);
        }
        if (wideColorEnforced) {
            return new ColorProbe(DisplayColorSpace.DISPLAY_P3, 1.0f, sdrWhiteNits);
        }
        return new ColorProbe(DisplayColorSpace.SRGB, 1.0f, sdrWhiteNits);
    }

    /// Queries Windows 10+ CCD active paths for per-monitor advanced color and SDR white level.
    private static Map<String, ColorProbe> queryColorProbes() {
        if (!GetDisplayConfigBufferSizes.available()
                || !QueryDisplayConfig.available()
                || !DisplayConfigGetDeviceInfo.available()) {
            return Map.of();
        }
        try (var arena = Arena.ofConfined()) {
            int qdcOnlyActivePaths = 2;
            var pathCount = arena.allocate(JAVA_INT);
            var modeCount = arena.allocate(JAVA_INT);
            if (GetDisplayConfigBufferSizes.number(qdcOnlyActivePaths, pathCount, modeCount) != 0) {
                return Map.of();
            }
            int numPaths = pathCount.get(JAVA_INT, 0);
            int numModes = modeCount.get(JAVA_INT, 0);
            if (numPaths <= 0 || numPaths > 256 || numModes < 0 || numModes > 4096) {
                return Map.of();
            }
            // DISPLAYCONFIG_PATH_INFO is 72 bytes; DISPLAYCONFIG_MODE_INFO is 64 bytes.
            var paths = arena.allocate(72L * numPaths, 4);
            var modes = arena.allocate(64L * Math.max(1, numModes), 8);
            if (QueryDisplayConfig.number(qdcOnlyActivePaths, pathCount, paths, modeCount, modes, NULL) != 0) {
                return Map.of();
            }
            int actualPaths = Math.min(numPaths, pathCount.get(JAVA_INT, 0));
            var result = new HashMap<String, ColorProbe>(actualPaths);
            var sourceName = arena.allocate(84, 4);
            var advColor = arena.allocate(32, 4);
            var whiteLevel = arena.allocate(24, 4);
            for (int i = 0; i < actualPaths; i++) {
                long pathOff = i * 72L;
                long srcAdapterId = paths.get(ValueLayout.JAVA_LONG_UNALIGNED, pathOff);
                int srcId = paths.get(JAVA_INT, pathOff + 8);
                long tgtAdapterId = paths.get(ValueLayout.JAVA_LONG_UNALIGNED, pathOff + 20);
                int tgtId = paths.get(JAVA_INT, pathOff + 28);

                sourceName.fill((byte) 0);
                sourceName.set(JAVA_INT, 0, 1); // DISPLAYCONFIG_DEVICE_INFO_GET_SOURCE_NAME
                sourceName.set(JAVA_INT, 4, 84);
                sourceName.set(ValueLayout.JAVA_LONG_UNALIGNED, 8, srcAdapterId);
                sourceName.set(JAVA_INT, 16, srcId);
                if (DisplayConfigGetDeviceInfo.number(sourceName) != 0) {
                    continue;
                }
                String device = sourceName.getString(20, StandardCharsets.UTF_16LE);
                if (device.isEmpty()) continue;

                advColor.fill((byte) 0);
                advColor.set(JAVA_INT, 0, 9); // DISPLAYCONFIG_DEVICE_INFO_GET_ADVANCED_COLOR_INFO
                advColor.set(JAVA_INT, 4, 32);
                advColor.set(ValueLayout.JAVA_LONG_UNALIGNED, 8, tgtAdapterId);
                advColor.set(JAVA_INT, 16, tgtId);
                if (DisplayConfigGetDeviceInfo.number(advColor) != 0) {
                    continue;
                }
                int advBits = advColor.get(JAVA_INT, 20);

                int sdrRaw = 0;
                whiteLevel.fill((byte) 0);
                whiteLevel.set(JAVA_INT, 0, 11); // DISPLAYCONFIG_DEVICE_INFO_GET_SDR_WHITE_LEVEL
                whiteLevel.set(JAVA_INT, 4, 24);
                whiteLevel.set(ValueLayout.JAVA_LONG_UNALIGNED, 8, tgtAdapterId);
                whiteLevel.set(JAVA_INT, 16, tgtId);
                if (DisplayConfigGetDeviceInfo.number(whiteLevel) == 0) {
                    sdrRaw = whiteLevel.get(JAVA_INT, 20);
                }
                result.put(device, interpretAdvancedColor(advBits, sdrRaw));
            }
            return result;
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    /// Queries per-monitor refresh rate, orientation, and probed color/HDR capabilities.
    private static DisplayCapabilities queryCapabilities(MemorySegment deviceName,
                                                         String deviceKey,
                                                         DisplaySubpixelOrder clearType,
                                                         Map<String, ColorProbe> probes,
                                                         Arena arena) {
        ColorProbe color = probes.getOrDefault(deviceKey, ColorProbe.SDR);
        try {
            var devMode = arena.allocate(220, 4);
            devMode.set(ValueLayout.JAVA_SHORT, 68, (short) 220);
            if (EnumDisplaySettingsW.number(deviceName, -1, devMode) == 0) {
                return new DisplayCapabilities(0f, clearType, color.colorSpace(), color.hdrHeadroom(),
                        DisplayMedium.STANDARD, color.sdrWhiteNits());
            }
            int fields = devMode.get(JAVA_INT, 72);
            float hz = 0f;
            if ((fields & 0x00400000) != 0) {
                int freq = devMode.get(JAVA_INT, 184);
                hz = freq > 1 ? (float) freq : 0f;
            }
            int orientation = (fields & 0x00000080) != 0 ? devMode.get(JAVA_INT, 84) : 0;
            return new DisplayCapabilities(hz, rotateClearType(clearType, orientation),
                    color.colorSpace(), color.hdrHeadroom(), DisplayMedium.STANDARD, color.sdrWhiteNits());
        } catch (RuntimeException ignored) {
            return new DisplayCapabilities(0f, clearType, color.colorSpace(), color.hdrHeadroom(),
                    DisplayMedium.STANDARD, color.sdrWhiteNits());
        }
    }

    /// Rotates a horizontal ClearType orientation according to `DEVMODEW.dmDisplayOrientation`.
    public static DisplaySubpixelOrder rotateClearType(DisplaySubpixelOrder base, int dmDisplayOrientation) {
        if (base != DisplaySubpixelOrder.RGB_HORIZONTAL && base != DisplaySubpixelOrder.BGR_HORIZONTAL) {
            return base;
        }
        return switch (dmDisplayOrientation & 3) {
            case 0 -> base;
            case 1 -> base == DisplaySubpixelOrder.RGB_HORIZONTAL
                    ? DisplaySubpixelOrder.RGB_VERTICAL : DisplaySubpixelOrder.BGR_VERTICAL;
            case 2 -> base == DisplaySubpixelOrder.RGB_HORIZONTAL
                    ? DisplaySubpixelOrder.BGR_HORIZONTAL : DisplaySubpixelOrder.RGB_HORIZONTAL;
            case 3 -> base == DisplaySubpixelOrder.RGB_HORIZONTAL
                    ? DisplaySubpixelOrder.BGR_VERTICAL : DisplaySubpixelOrder.RGB_VERTICAL;
            default -> base;
        };
    }

    /// Returns the preferred frame interval for the given `HMONITOR`, falling back to 60 Hz.
    long frameIntervalNanosForMonitor(long monitorHandle) {
        for (var display : displays()) {
            if (display.displayId() == monitorHandle) {
                return display.capabilities().frameIntervalNanos();
            }
        }
        return DisplayCapabilities.DEFAULT.frameIntervalNanos();
    }

    /// Reads a native RECT.
    static IntRect rect(MemorySegment p, int i) {
        int x = p.get(JAVA_INT,i), y = p.get(JAVA_INT,i+4);
        return new IntRect(x,y,p.get(JAVA_INT,i+8)-x,p.get(JAVA_INT,i+12)-y);
    }

    /// Converts monitor metrics before aligning desktop origins.
    private static Rect logical(IntRect r, float s) {
        return new Rect(r.x()/s,r.y()/s,r.width()/s,r.height()/s);
    }

    /// Selects the monitor with the largest logical intersection.
    DisplayInfo target(Rect r) {
        return displays().stream().max(Comparator.comparingDouble(d -> {
            var a = d.logicalBounds().intersect(r);
            return a.width()*a.height();
        })).orElseThrow();
    }
}
