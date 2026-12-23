package cloud.oruto.platform.web.internal.net;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// One full-duplex WebSocket. Enqueueing never waits on a slow peer.
@NotNullByDefault
public interface Connection extends AutoCloseable {
    /// Sends a UTF-8 control message.
    void text(String message);

    /// Sends an immutable binary frame. The caller must not modify the packet.
    void binary(byte @Unmodifiable [] packet);

    /// Disconnects, including pending reads and writes.
    @Override void close();
}
