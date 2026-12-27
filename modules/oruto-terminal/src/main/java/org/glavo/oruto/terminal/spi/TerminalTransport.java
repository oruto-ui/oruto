package org.glavo.oruto.terminal.spi;

import org.jetbrains.annotations.NotNullByDefault;
import java.io.IOException;
import java.util.OptionalInt;
import java.util.function.Consumer;

/// Duplex terminal byte stream. Closing must unblock outstanding reads.
@SuppressWarnings("exports")
@NotNullByDefault
public interface TerminalTransport extends AutoCloseable {
    /// Reads a chunk, returning -1 after the last byte.
    int read(byte[] buffer, int offset, int length) throws IOException;

    /// Writes an entire slice in order.
    void write(byte[] data, int offset, int length) throws IOException;

    /// Changes the character grid reported to the guest.
    void resize(int columns, int rows) throws IOException;

    /// Whether the guest is still running.
    boolean isAlive();

    /// Final process status when available.
    OptionalInt exitCode();

    /// Event-driven transports can deliver serialized chunks and EOF without a blocking reader.
    /// Return false to use the default reader thread.
    default boolean startPush(Consumer<byte[]> output, Runnable eof) { return false; }

    /// Releases the endpoint and stops delivery. Repeated calls are harmless.
    @Override void close() throws IOException;
}
