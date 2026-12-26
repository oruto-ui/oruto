package org.glavo.oruto.webview;

import org.jetbrains.annotations.*;
/// In-memory resource request.
@NotNullByDefault
@SuppressWarnings("exports")
public record WebResourceRequest(java.net.URI uri) {}
