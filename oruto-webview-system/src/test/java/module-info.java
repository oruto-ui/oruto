/// System browser integration contracts.
open module cloud.oruto.webview.system.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires cloud.oruto.webview.system;
    requires cloud.oruto.platform.win32;
    requires cloud.oruto.platform.macos;
    requires cloud.oruto.platform.xdg;
    requires cloud.oruto.render.cpu;
    uses cloud.oruto.webview.spi.WebViewEngineProvider;
}
