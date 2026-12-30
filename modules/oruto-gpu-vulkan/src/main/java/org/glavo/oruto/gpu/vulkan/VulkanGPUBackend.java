package org.glavo.oruto.gpu.vulkan;

import org.glavo.oruto.gpu.vulkan.internal.VulkanDevice;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Vulkan 1.1 factory. Construction does not access native code.
@NotNullByDefault
public final class VulkanGPUBackend implements GPUBackend {
    /// Native enumeration index, or -1 for automatic selection.
    private final int adapterIndex;

    /// Selects the highest-ranked graphics device when the device opens.
    public VulkanGPUBackend() { adapterIndex = -1; }

    /// Pins a nonnegative index from {@link VulkanGPUBackendProvider#enumerateAdapters}.
    public VulkanGPUBackend(int adapterIndex) {
        if (adapterIndex < 0) throw new IllegalArgumentException("Negative adapter index");
        this.adapterIndex = adapterIndex;
    }

    /// Opens the pinned physical adapter or the highest-ranked eligible device.
    @Override public GPUDevice createDevice() {
        return adapterIndex < 0 ? createDefault() : VulkanDevice.openPhysical(adapterIndex);
    }

    /// Prefers discrete, integrated, virtual, then software graphics.
    public static GPUDevice createDefault() { return VulkanDevice.open(-1); }

    /// Excludes CPU adapters.
    public static GPUDevice createHardware() { return VulkanDevice.open(-2); }

    /// Requires a CPU adapter.
    public static GPUDevice createSoftware() { return VulkanDevice.open(-3); }

    /// Counts adapters eligible for this backend, or zero when Vulkan is unavailable.
    public static int availablePhysicalDeviceCount() { return VulkanDevice.count(); }

    /// Selects a zero-based index in graphics-capable enumeration order.
    public static GPUDevice createForPhysicalDevice(int deviceIndex) {
        if (deviceIndex < 0) throw new IllegalArgumentException("Negative adapter index");
        return VulkanDevice.open(deviceIndex);
    }

    /// Identifies the backend before the first device opens.
    @Override public String backendId() { return "vulkan"; }

    /// Returns the pinned adapter enumeration index, or {@code -1} for automatic selection.
    @Override public int adapterIndex() { return adapterIndex; }
}
