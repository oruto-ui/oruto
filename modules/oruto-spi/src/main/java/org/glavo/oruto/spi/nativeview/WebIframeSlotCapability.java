package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.*;
import java.util.function.BiConsumer;

/// Browser-owned frame commands and channel messages.
@NotNullByDefault
public interface WebIframeSlotCapability {
    /// Navigates to a web page.
    void setURL(String url);
    /// Replaces inline content.
    void setHTML(String html);
    /// Sends a structured message.
    void postMessage(String channel, String payload);
    /// Replaces the incoming message handler.
    void setMessageListener(@Nullable BiConsumer<String, String> listener);
}
