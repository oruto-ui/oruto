package org.glavo.oruto.webview.spi;

import org.jetbrains.annotations.*;
import org.glavo.oruto.webview.*;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.spi.host.PlatformHost;
/// Selectable engine factory.
@NotNullByDefault
@SuppressWarnings("exports")
public interface WebViewEngineProvider {
    /// Stable provider identifier.
    String id();
    /// Presentation contract.
    WebViewPresentationMode presentationMode();
    /// Higher values win.
    int priority();
    /// Probes the current host.
    boolean isAvailable(PlatformHost host);
    /// Creates one unattached engine.
    WebViewEngine create(WebViewConfig config, PlatformHost host, WebViewHostCallbacks callbacks);
}
