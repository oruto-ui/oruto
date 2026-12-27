/// Window composition and browser contract tests.
open module org.glavo.oruto.webview.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.webview;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.render.gpu;

    provides org.glavo.oruto.webview.spi.WebViewEngineProvider with
            org.glavo.oruto.webview.tests.WebViewCoreTest.FailingProvider,
            org.glavo.oruto.webview.tests.WebViewCoreTest.WorkingProvider;
}
