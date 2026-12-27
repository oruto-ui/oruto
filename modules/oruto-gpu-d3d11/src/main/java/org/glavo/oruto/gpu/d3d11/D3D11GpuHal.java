package org.glavo.oruto.gpu.d3d11;

import org.glavo.oruto.gpu.d3d11.internal.D3D11Device;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;

/// Opens single-encoder D3D11 devices on 64-bit Windows.
@SuppressWarnings("exports")
@NotNullByDefault
public final class D3D11GpuHal implements GpuHal {
    /// Native enumeration index, or -1 for automatic selection.
    private final int adapterIndex;

    /// Selects hardware with WARP fallback when the device opens.
    public D3D11GpuHal() { adapterIndex = -1; }

    /// Pins a nonnegative index from {@link D3D11GpuHalProvider#enumerateAdapters}.
    public D3D11GpuHal(int adapterIndex) {
        if (adapterIndex < 0) throw new IllegalArgumentException("Negative adapter index");
        this.adapterIndex = adapterIndex;
    }

    /// Opens the pinned adapter or applies the hardware-first default policy.
    @Override public GpuDevice createDevice() {
        return adapterIndex < 0 ? createDefault() : open(false, adapterIndex);
    }

    /// Requests the default physical adapter.
    public static GpuDevice createHardware() {
        return open(false, -1);
    }

    /// Requests the Windows software rasterizer.
    public static GpuDevice createWarp() {
        return open(true, -1);
    }

    /// Falls back to WARP if no compatible physical device is available.
    public static GpuDevice createDefault() {
        try {
            return createHardware();
        } catch (IllegalStateException | GpuDeviceLostException hardware) {
            try {
                return createWarp();
            } catch (RuntimeException failure) {
                failure.addSuppressed(hardware);
                throw failure;
            }
        }
    }

    /// Rejects unsupported ABIs before resolving any DLL.
    private static GpuDevice open(boolean warp, int index) {
        if (!System.getProperty("os.name").startsWith("Windows") || ValueLayout.ADDRESS.byteSize() != 8) {
            throw new UnsupportedOperationException("Direct3D 11 requires 64-bit Windows");
        }
        return new D3D11Device(warp, index);
    }

    /// Identifies the backend before the first device opens.
    @Override public String backendId() { return "d3d11"; }
}
