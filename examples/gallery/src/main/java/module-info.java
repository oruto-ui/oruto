/// Application-owned platform selection and interactive showcase.
module org.glavo.oruto.example.gallery {
    requires static org.jetbrains.annotations;
    requires static jdk.management;
    requires java.net.http;
    requires transitive org.glavo.oruto.app;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.i18n;
    requires transitive org.glavo.oruto.platform.web;
    requires org.glavo.oruto.devtools;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.widgets.svg;
    requires org.glavo.oruto.widgets.collection;
    requires org.glavo.oruto.widgets.editor;
    requires org.glavo.oruto.widgets.osk;
    requires org.glavo.oruto.widgets.document;
    requires org.glavo.oruto.theme.spectrum2;
    requires org.glavo.oruto.theme.material3;
    requires org.glavo.oruto.theme.fluent2;
    requires org.glavo.oruto.charts;
    requires org.glavo.oruto.charts.scene3d;
    requires org.glavo.oruto.scene3d;
    requires org.glavo.oruto.particles;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.render.gpu;
    requires org.glavo.oruto.image;
    requires org.glavo.oruto.print;
    requires org.glavo.oruto.font;
    requires org.glavo.oruto.text;
    requires org.glavo.oruto.spi;

    uses org.glavo.oruto.spi.host.PlatformHostProvider;
    uses org.glavo.oruto.spi.output.SharedTextureOutputProvider;
    uses org.glavo.oruto.spi.gpu.GPUBackendProvider;
    uses org.glavo.oruto.webview.spi.WebViewEngineProvider;
    exports org.glavo.oruto.example.gallery;

    requires org.glavo.oruto.webview;
    requires org.glavo.oruto.media;
    requires transitive org.glavo.oruto.terminal;
    requires static org.glavo.oruto.media.mpv;
}
