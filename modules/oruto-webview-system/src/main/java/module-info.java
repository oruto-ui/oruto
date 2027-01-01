/// System browser adapters for native child views and composited surfaces.
module org.glavo.oruto.webview.system {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.win32.abi;
    requires org.glavo.oruto.macos.objc;
    requires transitive org.glavo.oruto.webview;
    exports org.glavo.oruto.webview.system;
    provides org.glavo.oruto.webview.spi.WebViewEngineProvider with
            org.glavo.oruto.webview.system.WebView2EngineProvider,
            org.glavo.oruto.webview.system.WebView2OSREngineProvider,
            org.glavo.oruto.webview.system.WkWebViewEngineProvider,
            org.glavo.oruto.webview.system.WebKitGtkEngineProvider;
}
