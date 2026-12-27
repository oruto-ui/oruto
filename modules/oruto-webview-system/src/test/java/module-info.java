/// System browser integration contracts.
open module org.glavo.oruto.webview.system.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.webview.system;
    requires org.glavo.oruto.platform.win32;
    requires org.glavo.oruto.platform.macos;
    requires org.glavo.oruto.platform.xdg;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.render.gpu;
    requires org.glavo.oruto.gpu.d3d11;
    uses org.glavo.oruto.webview.spi.WebViewEngineProvider;
}
