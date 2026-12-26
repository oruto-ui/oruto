/// OpenGL 3.3 Core and OpenGL ES 3.0 device providers using pure-Java FFM.
@SuppressWarnings("module")
module cloud.oruto.gpu.gl {
    requires static org.jetbrains.annotations;
    requires cloud.oruto.shader;
    requires cloud.oruto.win32.abi;
    requires transitive cloud.oruto.spi;

    exports cloud.oruto.gpu.gl;
    provides cloud.oruto.spi.gpu.GpuHalProvider
            with cloud.oruto.gpu.gl.GlGpuHalProvider, cloud.oruto.gpu.gl.GlesGpuHalProvider;
}
