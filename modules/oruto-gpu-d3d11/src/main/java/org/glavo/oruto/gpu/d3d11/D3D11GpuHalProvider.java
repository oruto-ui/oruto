package org.glavo.oruto.gpu.d3d11;

import org.glavo.oruto.gpu.d3d11.internal.Call;
import org.glavo.oruto.gpu.d3d11.internal.DxgiAdapters;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import java.lang.foreign.ValueLayout;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Discovers a complete 64-bit Windows Direct3D runtime.
@SuppressWarnings("exports")
@NotNullByDefault
public final class D3D11GpuHalProvider implements GpuHalProvider {
    /// Service loader entry point.
    public D3D11GpuHalProvider() {}

    /// Stable command-line identifier.
    @Override public String id() { return "d3d11"; }

    /// Advertised backend family.
    @Override public GpuBackendKind kind() { return GpuBackendKind.D3D11; }

    /// Standard native priority.
    @Override public int priority() { return 100; }

    /// Checks compatibility before opening any device or window.
    @Override public boolean isAvailable() {
        return System.getProperty("os.name", "").startsWith("Windows")
                && ValueLayout.ADDRESS.byteSize() == 8 && Call.isAvailable();
    }

    /// Creates a hardware-first Direct3D factory.
    @Override public GpuHal create() { return new D3D11GpuHal(); }

    /// Returns an immutable snapshot in native enumeration order without opening a swapchain.
    @Override public @Unmodifiable List<GpuAdapterInfo> enumerateAdapters(NativeSurfaceKind surface) {
        return isAvailable(surface) ? DxgiAdapters.enumerateAdapters() : List.of();
    }

    /// Binds a physical index from the current enumeration without automatic substitution.
    @Override public GpuHal create(int adapterIndex) { return new D3D11GpuHal(adapterIndex); }
}
