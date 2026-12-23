/// Standalone desktop and native-image smoke entry point.
@SuppressWarnings("module")
module cloud.oruto.demo.win32 {
    requires static org.jetbrains.annotations;
    requires cloud.oruto.platform.win32;
    requires cloud.oruto.core;
    requires cloud.oruto.demo;
    requires cloud.oruto.widgets;
    requires cloud.oruto.render.cpu;
    requires cloud.oruto.render.gpu;
    requires cloud.oruto.gpu.d3d11;

    exports cloud.oruto.demo.win32;
}
