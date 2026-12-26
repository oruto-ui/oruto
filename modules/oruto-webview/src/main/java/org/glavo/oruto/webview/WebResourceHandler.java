package org.glavo.oruto.webview;

import org.jetbrains.annotations.*;
/// Resolves application-owned resources synchronously.
@NotNullByDefault
@SuppressWarnings("exports")
public interface WebResourceHandler {
    /// Null indicates a missing resource.
    @Nullable WebResourceResponse handle(WebResourceRequest request);
}
