package org.glavo.oruto.gpu.d3d11;

import org.glavo.oruto.gpu.d3d11.internal.D3D11Device;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;

/// Opens single-encoder D3D11 devices on 64-bit Windows.
@SuppressWarnings("exports")
@NotNullByDefault
public final class D3D11GpuHal implements GpuHal {
    /// Creates a provider without loading native libraries.
    public D3D11GpuHal() {}

    /// Opens a hardware device with WARP fallback.
    @Override public GpuDevice createDevice() {
        return createDefault();
    }

    /// Requests the default physical adapter.
    public static GpuDevice createHardware() {
        return open(false);
    }

    /// Requests the Windows software rasterizer.
    public static GpuDevice createWarp() {
        return open(true);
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
    private static GpuDevice open(boolean warp) {
        if (!System.getProperty("os.name").startsWith("Windows") || ValueLayout.ADDRESS.byteSize() != 8) {
            throw new UnsupportedOperationException("Direct3D 11 requires 64-bit Windows");
        }
        return new D3D11Device(warp);
    }

    /// Identifies the backend before the first device opens.
    @Override public String backendId() { return "d3d11"; }
}
