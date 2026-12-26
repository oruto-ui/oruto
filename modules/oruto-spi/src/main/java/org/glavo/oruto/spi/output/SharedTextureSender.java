package org.glavo.oruto.spi.output;

import org.jetbrains.annotations.*;

/// Protocol registration independent of caller-owned textures.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SharedTextureSender extends AutoCloseable {
    /// Public stream name.
    String senderName();
    /// Required storage namespace.
    SharedTextureHandleKind handleKind();
    /// Flushes within the protocol's synchronization window.
    void publish(SharedRenderTarget target);
    /// Unregisters this sender without closing its targets.
    @Override void close();
}
