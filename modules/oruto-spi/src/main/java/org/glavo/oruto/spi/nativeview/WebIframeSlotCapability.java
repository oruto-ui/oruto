package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.*;
import java.util.function.BiConsumer;

/// Browser-owned frame commands and channel messages.
@NotNullByDefault
@SuppressWarnings("exports")
public interface WebIframeSlotCapability {
    /// Navigates to a web page.
    void setUrl(String url);
    /// Replaces inline content.
    void setHtml(String html);
    /// Sends a structured message.
    void postMessage(String channel, String payload);
    /// Replaces the incoming message handler.
    void setMessageListener(@Nullable BiConsumer<String, String> listener);
}
