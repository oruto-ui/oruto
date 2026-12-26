/// OpenGL 3.3 Core and OpenGL ES 3.0 backend tests.
@SuppressWarnings("module")
open module cloud.oruto.gpu.gl.tests {
    uses cloud.oruto.spi.gpu.GpuHalProvider;
    requires static org.jetbrains.annotations;
    requires cloud.oruto.shader;
    requires org.junit.jupiter.api;
    requires cloud.oruto.gpu.gl;
    requires cloud.oruto.platform.win32;
    requires cloud.oruto.render.gpu;
    requires cloud.oruto.render.cpu;
    requires cloud.oruto.core;
    requires cloud.oruto.image;
    requires cloud.oruto.font;
    requires cloud.oruto.text;
}
