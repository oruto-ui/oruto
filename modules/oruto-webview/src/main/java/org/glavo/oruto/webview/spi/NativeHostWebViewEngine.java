package org.glavo.oruto.webview.spi;

import org.jetbrains.annotations.*;
import org.glavo.oruto.webview.*;

/// Engine backed by a native slot.
@NotNullByDefault
public interface NativeHostWebViewEngine extends WebViewEngine {
    /// Binds a live slot.
    void attach(org.glavo.oruto.spi.nativeview.NativeViewHandle handle);
    /// Releases the slot.
    void detach();
}
