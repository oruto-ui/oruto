package org.glavo.oruto.gpu.vulkan.tests;

import org.glavo.oruto.gpu.vulkan.VulkanGPUBackend;
import org.glavo.oruto.parity.CPUParitySuite;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.jetbrains.annotations.NotNullByDefault;

/// Verifies the same SPIR-V and pixel tolerances on every Vulkan graphics adapter.
@NotNullByDefault
class VulkanCPUParityTest extends CPUParitySuite {
    /// Includes both integrated and discrete adapters on hybrid systems.
    @Override protected int adapterCount() {
        return VulkanGPUBackend.availablePhysicalDeviceCount();
    }

    /// Bypasses default adapter ranking.
    @Override protected GPUDevice open(int index) {
        return VulkanGPUBackend.createForPhysicalDevice(index);
    }
}
