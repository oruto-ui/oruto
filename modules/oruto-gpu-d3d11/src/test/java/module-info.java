/// WARP and native presentation tests.
@SuppressWarnings("module")
open module org.glavo.oruto.gpu.d3d11.tests {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.shader;
    requires org.glavo.oruto.win32.abi;
    requires jdk.management;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.gpu.d3d11;
    requires org.glavo.oruto.platform.win32;
    requires org.glavo.oruto.render.gpu;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.image;
    requires org.glavo.oruto.font;
    requires org.glavo.oruto.text;
}
