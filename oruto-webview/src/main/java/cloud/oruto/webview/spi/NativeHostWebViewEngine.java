package cloud.oruto.webview.spi;

import org.jetbrains.annotations.*;
import cloud.oruto.webview.*;
import java.util.concurrent.CompletableFuture;

/// Engine backed by a native slot.
@NotNullByDefault
@SuppressWarnings("exports")
public interface NativeHostWebViewEngine extends WebViewEngine {
    /// Binds a live slot.
    void attach(cloud.oruto.spi.nativeview.NativeViewHandle handle);
    /// Releases the slot.
    void detach();
}
