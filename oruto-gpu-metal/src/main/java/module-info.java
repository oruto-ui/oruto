/// Metal device provider using system frameworks.
@SuppressWarnings("module")
module cloud.oruto.gpu.metal {
    requires static org.jetbrains.annotations;
    requires cloud.oruto.shader;
    requires transitive cloud.oruto.spi;

    exports cloud.oruto.gpu.metal;
    provides cloud.oruto.spi.gpu.GpuHalProvider with cloud.oruto.gpu.metal.MetalGpuHalProvider;
}
