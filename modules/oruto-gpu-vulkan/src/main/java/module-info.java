/// Vulkan 1.1 device provider using the host loader.
module org.glavo.oruto.gpu.vulkan {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.win32.abi;
    requires org.glavo.oruto.shader;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.gpu.vulkan;
    provides org.glavo.oruto.spi.gpu.GPUBackendProvider with org.glavo.oruto.gpu.vulkan.VulkanGPUBackendProvider;
}
