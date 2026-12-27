package org.glavo.oruto.gpu.metal;

import org.glavo.oruto.gpu.metal.internal.MetalDevice;
import org.glavo.oruto.gpu.metal.internal.MetalObjc;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Lazy discovery without loading frameworks during service enumeration.
@SuppressWarnings("exports")
@NotNullByDefault
public final class MetalGpuHalProvider implements GpuHalProvider {
    /// ServiceLoader entry point.
    public MetalGpuHalProvider() {}

    /// Platform and ABI gate independent of native access.
    public static boolean isAvailable(String osName, long pointerBytes) {
        return pointerBytes == 8 && osName.toLowerCase(Locale.ROOT).contains("mac");
    }

    /// Stable backend identifier.
    @Override public String id() { return "metal"; }
    /// Native rendering API.
    @Override public GpuBackendKind kind() { return GpuBackendKind.METAL; }
    /// Preferred on macOS.
    @Override public int priority() { return 100; }
    /// Requires both the framework and a default adapter.
    @Override public boolean isAvailable() { return MetalObjc.isAvailable(); }
    /// Creates a factory without retaining a device.
    @Override public GpuHal create() { return new MetalGpuHal(); }

    /// Returns an immutable snapshot in native enumeration order without opening a swapchain.
    @Override public @Unmodifiable List<GpuAdapterInfo> enumerateAdapters(NativeSurfaceKind surface) {
        return isAvailable(surface) ? MetalDevice.enumerateAdapters() : List.of();
    }

    /// Binds a physical index from the current enumeration without automatic substitution.
    @Override public GpuHal create(int adapterIndex) { return new MetalGpuHal(adapterIndex); }
}
