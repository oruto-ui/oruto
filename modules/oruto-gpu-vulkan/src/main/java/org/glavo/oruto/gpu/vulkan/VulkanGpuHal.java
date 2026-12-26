package org.glavo.oruto.gpu.vulkan;

import org.glavo.oruto.gpu.vulkan.internal.VulkanDevice;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Vulkan 1.1 factory. Construction does not access native code.
@NotNullByDefault
@SuppressWarnings("exports")
public final class VulkanGpuHal implements GpuHal {
    /// Creates a lazy device factory.
    public VulkanGpuHal() {}

    /// Opens the highest-ranked graphics adapter.
    @Override public GpuDevice createDevice() { return createDefault(); }

    /// Prefers discrete, integrated, virtual, then software graphics.
    public static GpuDevice createDefault() { return VulkanDevice.open(-1); }

    /// Excludes CPU adapters.
    public static GpuDevice createHardware() { return VulkanDevice.open(-2); }

    /// Requires a CPU adapter.
    public static GpuDevice createSoftware() { return VulkanDevice.open(-3); }

    /// Counts adapters eligible for this backend, or zero when Vulkan is unavailable.
    public static int availablePhysicalDeviceCount() { return VulkanDevice.count(); }

    /// Selects a zero-based index in graphics-capable enumeration order.
    public static GpuDevice createForPhysicalDevice(int deviceIndex) {
        if (deviceIndex < 0) throw new IllegalArgumentException("Negative adapter index");
        return VulkanDevice.open(deviceIndex);
    }

    /// Identifies the backend before the first device opens.
    @Override public String backendId() { return "vulkan"; }
}
