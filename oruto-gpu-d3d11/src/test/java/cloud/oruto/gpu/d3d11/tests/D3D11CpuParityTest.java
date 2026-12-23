package cloud.oruto.gpu.d3d11.tests;

import cloud.oruto.gpu.d3d11.D3D11GpuHal;
import cloud.oruto.parity.CpuParitySuite;
import cloud.oruto.spi.gpu.GpuDevice;
import org.jetbrains.annotations.NotNullByDefault;

/// Checks all seven scenes against the Windows software adapter.
@NotNullByDefault
class D3D11CpuParityTest extends CpuParitySuite {
    /// WARP is only available on Windows.
    @Override protected int adapterCount() {
        return System.getProperty("os.name").startsWith("Windows") ? 1 : 0;
    }

    /// Returns a new WARP device.
    @Override protected GpuDevice open(int index) {
        return D3D11GpuHal.createWarp();
    }
}
