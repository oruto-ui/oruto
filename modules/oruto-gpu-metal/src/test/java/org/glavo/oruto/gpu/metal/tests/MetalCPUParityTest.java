package org.glavo.oruto.gpu.metal.tests;

import org.glavo.oruto.gpu.metal.MetalGPUBackend;
import org.glavo.oruto.parity.CPUParitySuite;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.jetbrains.annotations.NotNullByDefault;

/// Verifies the same MSL and pixel tolerances on every Metal graphics adapter.
@NotNullByDefault
class MetalCPUParityTest extends CPUParitySuite {
    /// Only the system default device is selected.
    @Override protected int adapterCount() {
        return (new org.glavo.oruto.gpu.metal.MetalGPUBackendProvider().isAvailable() ? 1 : 0);
    }

    /// Creates an independent adapter lifetime.
    @Override protected GPUDevice open(int index) {
        return MetalGPUBackend.createDefault();
    }
}
