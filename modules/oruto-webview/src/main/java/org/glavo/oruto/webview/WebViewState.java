package org.glavo.oruto.webview;

import org.jetbrains.annotations.*;
/// Observable navigation state.
@NotNullByDefault
@SuppressWarnings("exports")
public record WebViewState(String url, String title, boolean loading, float progress, boolean canGoBack, boolean canGoForward) {}
