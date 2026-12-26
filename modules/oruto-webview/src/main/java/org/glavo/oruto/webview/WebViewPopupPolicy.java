package org.glavo.oruto.webview;

import org.jetbrains.annotations.*;
/// Disposition of requested popup URLs.
@NotNullByDefault
@SuppressWarnings("exports")
public enum WebViewPopupPolicy { BLOCK, OPEN_IN_SAME_VIEW, DELEGATE_CALLBACK }
