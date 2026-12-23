package cloud.oruto.gpu.metal.tests;

import cloud.oruto.gpu.metal.MetalGpuHal;
import cloud.oruto.parity.CpuParitySuite;
import cloud.oruto.spi.gpu.GpuDevice;
import org.jetbrains.annotations.NotNullByDefault;

/// Verifies the same MSL and pixel tolerances on every Metal graphics adapter.
@NotNullByDefault
class MetalCpuParityTest extends CpuParitySuite {
    /// Only the system default device is selected.
    @Override protected int adapterCount() {
        return (new cloud.oruto.gpu.metal.MetalGpuHalProvider().isAvailable() ? 1 : 0);
    }

    /// Creates an independent adapter lifetime.
    @Override protected GpuDevice open(int index) {
        return MetalGpuHal.createDefault();
    }
}
