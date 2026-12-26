package org.glavo.oruto.webview.spi;

import org.jetbrains.annotations.*;
import org.glavo.oruto.webview.*;
import java.util.concurrent.CompletableFuture;

/// Platform-thread browser engine.
@NotNullByDefault
@SuppressWarnings("exports")
public interface WebViewEngine extends AutoCloseable {
    /// Navigates the current view.
    void loadUrl(String url);
    /// Loads an inline document.
    void loadHtml(String html, @Nullable String baseUrl);
    /// Refreshes the current entry.
    void reload();
    /// Cancels loading.
    void stop();
    /// Visits the preceding entry.
    void goBack();
    /// Visits the following entry.
    void goForward();
    /// Returns a serialized result when supported.
    CompletableFuture<String> evaluateJs(String script);
    /// Sends an application message.
    void postMessage(String channel, String payload);
    /// Updates keyboard focus.
    void setFocused(boolean focused);
    /// Viewport size in logical units.
    void resize(float width, float height, float scale);
    /// Releases engine resources.
    @Override void close();
}
