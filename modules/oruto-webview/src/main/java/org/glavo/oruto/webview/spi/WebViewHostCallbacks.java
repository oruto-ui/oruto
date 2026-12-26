package org.glavo.oruto.webview.spi;

import org.jetbrains.annotations.*;
import org.glavo.oruto.webview.*;
import java.util.concurrent.CompletableFuture;

/// Engine notifications on the UI thread.
@NotNullByDefault
@SuppressWarnings("exports")
public interface WebViewHostCallbacks {
    /// Replaces navigation state.
    void onStateChanged(WebViewState state);
    /// Delivers an application message.
    void onMessageFromJs(String channel, String payload);
    /// Applies popup policy.
    void onPopupRequested(java.net.URI uri);
    /// Changes pointer feedback.
    void onCursorChanged(org.glavo.oruto.spi.surface.CursorShape cursor);
    /// Updates the window-relative caret.
    void onImeAnchorChanged(org.glavo.oruto.spi.ime.ImeAnchor anchor);
    /// Resolves registered custom schemes.
    @Nullable WebResourceResponse resolveScheme(WebResourceRequest request);

    /// Schemes known at engine attachment.
    default java.util.@Unmodifiable Set<String> registeredSchemes() { return java.util.Set.of(); }
}
