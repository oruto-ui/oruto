/// Native and offscreen browser embedding.
module org.glavo.oruto.webview {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.core;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.webview;
    exports org.glavo.oruto.webview.spi;

    uses org.glavo.oruto.webview.spi.WebViewEngineProvider;
    provides org.glavo.oruto.webview.spi.WebViewEngineProvider with org.glavo.oruto.webview.WebIframeWebViewEngineProvider;
}
