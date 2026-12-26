/// Application-owned platform selection and interactive showcase.
module cloud.oruto.demo {
    requires static org.jetbrains.annotations;
    requires static jdk.management;
    requires java.net.http;
    requires cloud.oruto.core;
    requires cloud.oruto.i18n;
    requires cloud.oruto.platform.web;
    requires cloud.oruto.devtools;
    requires cloud.oruto.widgets;
    requires cloud.oruto.theme.spectrum2;
    requires cloud.oruto.charts;
    requires cloud.oruto.scene3d;
    requires cloud.oruto.render.cpu;
    requires cloud.oruto.render.gpu;
    requires cloud.oruto.image;
    requires cloud.oruto.print;
    requires cloud.oruto.font;
    requires cloud.oruto.text;
    requires cloud.oruto.spi;

    uses cloud.oruto.spi.host.PlatformHostProvider;
    uses cloud.oruto.spi.output.SharedTextureOutputProvider;
    uses cloud.oruto.spi.gpu.GpuHalProvider;
    uses cloud.oruto.webview.spi.WebViewEngineProvider;
    exports cloud.oruto.demo;

    requires cloud.oruto.webview;
}
