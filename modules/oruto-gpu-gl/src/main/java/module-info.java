/// OpenGL 3.3 Core and OpenGL ES 3.0 device providers using pure-Java FFM.
module org.glavo.oruto.gpu.gl {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.shader;
    requires org.glavo.oruto.win32.abi;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.gpu.gl;
    provides org.glavo.oruto.spi.gpu.GPUBackendProvider
            with org.glavo.oruto.gpu.gl.OpenGLBackendProvider, org.glavo.oruto.gpu.gl.GLESBackendProvider;
}
