/// Metal device provider using system frameworks.
module org.glavo.oruto.gpu.metal {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.macos.objc;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.shader;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.gpu.metal;
    provides org.glavo.oruto.spi.gpu.GPUBackendProvider with org.glavo.oruto.gpu.metal.MetalGPUBackendProvider;
}
