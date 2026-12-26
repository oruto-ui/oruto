/// Vulkan 1.1 device provider using the host loader.
@SuppressWarnings("module")
module cloud.oruto.gpu.vulkan {
    requires static org.jetbrains.annotations;
    requires cloud.oruto.shader;
    requires transitive cloud.oruto.spi;

    exports cloud.oruto.gpu.vulkan;
    provides cloud.oruto.spi.gpu.GpuHalProvider with cloud.oruto.gpu.vulkan.VulkanGpuHalProvider;
}
