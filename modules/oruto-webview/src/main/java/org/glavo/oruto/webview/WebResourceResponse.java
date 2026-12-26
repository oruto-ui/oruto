package org.glavo.oruto.webview;

import org.jetbrains.annotations.*;
import java.nio.charset.StandardCharsets;

/// Immutable in-memory response.
@NotNullByDefault
@SuppressWarnings("exports")
public record WebResourceResponse(int status, String mimeType, byte @Unmodifiable [] body) {
    /// Snapshots the response.
    public WebResourceResponse { body = body.clone(); }
    /// Returns an independent copy.
    @Override public byte @Unmodifiable [] body() { return body.clone(); }
    /// UTF-8 HTML success.
    public static WebResourceResponse html(String html) {
        return new WebResourceResponse(200, "text/html", html.getBytes(StandardCharsets.UTF_8));
    }
}
