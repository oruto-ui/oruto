package org.glavo.oruto.gpu.metal.tests;

import org.glavo.oruto.gpu.metal.MetalGpuHal;
import org.glavo.oruto.parity.CPUParitySuite;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.jetbrains.annotations.NotNullByDefault;

/// Verifies the same MSL and pixel tolerances on every Metal graphics adapter.
@NotNullByDefault
class MetalCpuParityTest extends CPUParitySuite {
    /// Only the system default device is selected.
    @Override protected int adapterCount() {
        return (new org.glavo.oruto.gpu.metal.MetalGpuHalProvider().isAvailable() ? 1 : 0);
    }

    /// Creates an independent adapter lifetime.
    @Override protected GPUDevice open(int index) {
        return MetalGpuHal.createDefault();
    }
}
