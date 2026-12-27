package org.glavo.oruto.platform.web.internal.net;

import org.glavo.oruto.platform.web.WebMirrorRole;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// One full-duplex WebSocket. Enqueueing never waits on a slow peer.
@NotNullByDefault
public interface Connection extends AutoCloseable {
    /// Ordinary web sessions accept input.
    default WebMirrorRole role() { return WebMirrorRole.INTERACTIVE; }

    /// Sends a UTF-8 control message.
    void text(String message);

    /// Sends an immutable binary frame. The caller must not modify the packet.
    void binary(byte @Unmodifiable [] packet);

    /// Sends a close status when supported by the transport.
    default void close(int status) { close(); }

    /// Disconnects, including pending reads and writes.
    @Override void close();
}
