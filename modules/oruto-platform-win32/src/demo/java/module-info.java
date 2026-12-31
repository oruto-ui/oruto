/// Standalone self-contained Win32 desktop and native-image smoke entry point.
@SuppressWarnings("module")
module org.glavo.oruto.platform.win32.demo {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.platform.win32;
    requires org.glavo.oruto.app;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.render.gpu;
    requires org.glavo.oruto.gpu.d3d11;

    exports org.glavo.oruto.platform.win32.demo;
}
