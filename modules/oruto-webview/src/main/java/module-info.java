/// Native and offscreen browser embedding.
module cloud.oruto.webview {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.core;
    requires transitive cloud.oruto.spi;

    exports cloud.oruto.webview;
    exports cloud.oruto.webview.spi;

    uses cloud.oruto.webview.spi.WebViewEngineProvider;
    provides cloud.oruto.webview.spi.WebViewEngineProvider with cloud.oruto.webview.WebIframeWebViewEngineProvider;
}
