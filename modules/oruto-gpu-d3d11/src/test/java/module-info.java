/// WARP and native presentation tests.
@SuppressWarnings("module")
open module cloud.oruto.gpu.d3d11.tests {
    requires static org.jetbrains.annotations;
    requires cloud.oruto.shader;
    requires jdk.management;
    requires org.junit.jupiter.api;
    requires cloud.oruto.gpu.d3d11;
    requires cloud.oruto.platform.win32;
    requires cloud.oruto.render.gpu;
    requires cloud.oruto.render.cpu;
    requires cloud.oruto.core;
    requires cloud.oruto.image;
    requires cloud.oruto.font;
    requires cloud.oruto.text;
}
