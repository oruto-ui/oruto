package org.glavo.oruto.webview.spi;

import org.jetbrains.annotations.*;
import org.glavo.oruto.webview.*;
import java.util.concurrent.CompletableFuture;

/// Offscreen browser input and frame bridge.
@NotNullByDefault
@SuppressWarnings("exports")
public interface OsrWebViewEngine extends WebViewEngine {
    /// Borrows the frame mailbox.
    void attach(org.glavo.oruto.spi.external.ExternalSurfaceChannel channel);
    /// Borrows the frame mailbox and the owning window when supplied by the platform.
    default void attach(org.glavo.oruto.spi.external.ExternalSurfaceChannel channel, long parentNativeHandle) {
        attach(channel);
    }
    /// Receives local pointer and wheel samples.
    void sendPointerEvent(org.glavo.oruto.core.input.PointerEvent event);
    /// Receives key transitions.
    void sendKeyEvent(org.glavo.oruto.core.input.KeyEvent event);
    /// Receives IME composition updates.
    void sendImeEvent(org.glavo.oruto.spi.ime.ImeEvent event);
}
