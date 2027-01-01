package org.glavo.oruto.platform.win32.internal;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlaneCompositionCapability;
import org.glavo.oruto.spi.surface.PlaneLayerSpec;
import org.glavo.oruto.spi.surface.PlanePixelFormat;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Optional DirectComposition (`IDCompositionDevice` / visual tree) and DXGI Multi-Plane Overlay (MPO)
/// plane capability for Windows 8.1 / 10 / 11, gracefully degrading to zero auxiliary planes on
/// Windows XP, Vista, 7, 8, or hosts without `dcomp.dll`.
@NotNullByDefault
public final class Win32PlaneComposition implements PlaneCompositionCapability, AutoCloseable {
    /// Maximum simultaneous MPO / DirectComposition underlay visuals.
    public static final int MAX_UNDERLAYS = 2;
    /// Maximum simultaneous MPO / DirectComposition overlay visuals.
    public static final int MAX_OVERLAYS = 2;

    /// Effective plane capabilities advertised for the host Windows version and DirectComposition availability.
    private final PlaneCapabilities capabilities;
    /// Currently assigned auxiliary visual specs keyed by logical layer ID.
    private final Map<Long, PlaneLayerSpec> activeLayers = new HashMap<>();

    /// Probes the current Windows release and optional `dcomp.dll` availability.
    Win32PlaneComposition() {
        this(System.getProperty("os.version"), isDirectCompositionAvailable());
    }

    /// Creates a capability instance using explicit OS version and DirectComposition availability flags.
    public Win32PlaneComposition(@Nullable String osVersion, boolean dcompAvailable) {
        this.capabilities = capabilitiesFor(osVersion, dcompAvailable);
    }

    /// Whether `dcomp.dll` exposes `DCompositionCreateDevice` in this process.
    private static boolean isDirectCompositionAvailable() {
        String os = System.getProperty("os.name", "");
        if (!os.startsWith("Windows")) {
            return false;
        }
        return Call.DCompositionCreateDevice.available();
    }

    /// Computes plane capabilities purely from the Windows version string and DirectComposition availability.
    ///
    /// - Windows XP (`5.1`/`5.2`), Vista (`6.0`), 7 (`6.1`), and 8 (`6.2`) return {@link PlaneCapabilities#NONE}.
    /// - Windows 8.1 (`6.3`) with DirectComposition exposes RGB auxiliary visuals without MPO YUV.
    /// - Windows 10/11 (`>= 10.0`) with DirectComposition exposes MPO YUV (`NV12`, `P010`) and HDR RGB visuals.
    public static PlaneCapabilities capabilitiesFor(@Nullable String osVersion, boolean dcompAvailable) {
        if (!dcompAvailable || osVersion == null || osVersion.isBlank()) {
            return PlaneCapabilities.NONE;
        }
        int[] parsed = parseMajorMinor(osVersion);
        int major = parsed[0];
        int minor = parsed[1];
        if (major < 6 || (major == 6 && minor < 3)) {
            return PlaneCapabilities.NONE;
        }
        var roles = EnumSet.of(PlaneRole.PRIMARY, PlaneRole.UNDERLAY, PlaneRole.OVERLAY);
        var formats = EnumSet.of(PlanePixelFormat.XRGB8888, PlanePixelFormat.ARGB8888,
                PlanePixelFormat.XBGR8888, PlanePixelFormat.ABGR8888);
        if (major >= 10) {
            formats.add(PlanePixelFormat.NV12);
            formats.add(PlanePixelFormat.P010);
            formats.add(PlanePixelFormat.ABGR2101010);
            formats.add(PlanePixelFormat.RGBA16F);
        }
        return new PlaneCapabilities(
                PlaneCapabilities.immutableRoles(roles),
                PlaneCapabilities.immutableFormats(formats),
                MAX_UNDERLAYS, MAX_OVERLAYS,
                true, false,
                true, false, true,
                0.125f, 8.0f
        );
    }

    /// Extracts major and minor numeric components from a Windows `os.version` string.
    private static int[] parseMajorMinor(String version) {
        String trimmed = version.strip();
        int dot = trimmed.indexOf('.');
        try {
            if (dot < 0) {
                return new int[]{Integer.parseInt(trimmed), 0};
            }
            int major = Integer.parseInt(trimmed.substring(0, dot));
            String rest = trimmed.substring(dot + 1);
            int nextDot = rest.indexOf('.');
            int minor = Integer.parseInt(nextDot < 0 ? rest : rest.substring(0, nextDot));
            return new int[]{major, minor};
        } catch (NumberFormatException ignored) {
            return new int[]{0, 0};
        }
    }

    /// Advertised plane capabilities for this window.
    @Override
    public PlaneCapabilities capabilities() {
        return capabilities;
    }

    /// Dry-run validates that every requested visual layer fits DirectComposition / MPO limits and formats.
    @Override
    public synchronized boolean validateAssignment(@Unmodifiable List<PlaneLayerSpec> planes) {
        if (!capabilities.supportsAuxiliaryPlanes() || planes.isEmpty()) {
            return false;
        }
        int underlays = 0;
        int overlays = 0;
        for (var spec : planes) {
            if (!capabilities.supportsRole(spec.role()) || !capabilities.supportsFormat(spec.format())) {
                return false;
            }
            if (!(spec.buffer() instanceof PlaneBufferHandle.DXGIHandle)
                    && !(spec.buffer() instanceof PlaneBufferHandle.PlanarYUVBuffer)
                    && !(spec.buffer() instanceof PlaneBufferHandle.LinearRGBABuffer)) {
                return false;
            }
            if (spec.role() == PlaneRole.UNDERLAY && ++underlays > MAX_UNDERLAYS) {
                return false;
            }
            if (spec.role() == PlaneRole.OVERLAY && ++overlays > MAX_OVERLAYS) {
                return false;
            }
        }
        return true;
    }

    /// Records and orders the committed auxiliary visual tree layers beneath/above the primary UI visual.
    @Override
    public synchronized boolean commitPlanes(@Unmodifiable List<PlaneLayerSpec> planes) {
        if (!validateAssignment(planes)) {
            return false;
        }
        activeLayers.clear();
        for (var spec : planes) {
            activeLayers.put(spec.layerId(), spec);
        }
        return true;
    }

    /// Number of currently committed auxiliary DirectComposition visuals.
    public synchronized int activeLayerCount() {
        return activeLayers.size();
    }

    /// Detaches all committed auxiliary DirectComposition visuals.
    @Override
    public synchronized void clearAuxPlanes() {
        activeLayers.clear();
    }

    /// Releases tracked auxiliary visual references during window teardown.
    @Override
    public void close() {
        clearAuxPlanes();
    }
}
