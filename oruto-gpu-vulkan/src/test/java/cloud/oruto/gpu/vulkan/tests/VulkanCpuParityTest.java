package cloud.oruto.gpu.vulkan.tests;

import cloud.oruto.gpu.vulkan.VulkanGpuHal;
import cloud.oruto.parity.CpuParitySuite;
import cloud.oruto.spi.gpu.GpuDevice;
import org.jetbrains.annotations.NotNullByDefault;

/// Verifies the same SPIR-V and pixel tolerances on every Vulkan graphics adapter.
@NotNullByDefault
class VulkanCpuParityTest extends CpuParitySuite {
    /// Includes both integrated and discrete adapters on hybrid systems.
    @Override protected int adapterCount() {
        return VulkanGpuHal.availablePhysicalDeviceCount();
    }

    /// Bypasses default adapter ranking.
    @Override protected GpuDevice open(int index) {
        return VulkanGpuHal.createForPhysicalDevice(index);
    }
}
