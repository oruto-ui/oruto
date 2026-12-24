package cloud.oruto.webview.spi;

import org.jetbrains.annotations.*;
import cloud.oruto.webview.*;
import java.util.concurrent.CompletableFuture;

/// Offscreen browser input and frame bridge.
@NotNullByDefault
@SuppressWarnings("exports")
public interface OsrWebViewEngine extends WebViewEngine {
    /// Borrows the frame mailbox.
    void attach(cloud.oruto.spi.external.ExternalSurfaceChannel channel);
    /// Receives local pointer and wheel samples.
    void sendPointerEvent(cloud.oruto.core.input.PointerEvent event);
    /// Receives key transitions.
    void sendKeyEvent(cloud.oruto.core.input.KeyEvent event);
    /// Receives IME composition updates.
    void sendImeEvent(cloud.oruto.spi.ime.ImeEvent event);
}
