/// System browser adapters for native child views.
module cloud.oruto.webview.system {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.webview;
    exports cloud.oruto.webview.system;
    provides cloud.oruto.webview.spi.WebViewEngineProvider with
            cloud.oruto.webview.system.WebView2EngineProvider,
            cloud.oruto.webview.system.WkWebViewEngineProvider,
            cloud.oruto.webview.system.WebKitGtkEngineProvider;
}
