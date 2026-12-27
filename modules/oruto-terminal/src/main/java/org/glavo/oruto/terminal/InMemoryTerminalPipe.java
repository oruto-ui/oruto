package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.terminal.spi.TerminalTransport;
import org.jetbrains.annotations.Nullable;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.function.BiConsumer;

/// A bounded, bidirectional byte pipe. Each side can be passed to a different guest or reader.
@SuppressWarnings("exports")
@NotNullByDefault
public final class InMemoryTerminalPipe implements TerminalTransport {
    /// Connected endpoints.
    @NotNullByDefault
    public record Pair(InMemoryTerminalPipe host, InMemoryTerminalPipe guest) {}

    /// The two endpoints signal EOF independently of any blocked writer.
    private final Channel inbound, outbound;

    /// Creates the host side of a connected pair.
    public InMemoryTerminalPipe() { this(new Channel(), new Channel()); }

    /// Creates an endpoint with shared channels.
    private InMemoryTerminalPipe(Channel inbound, Channel outbound) {
        this.inbound = inbound;
        this.outbound = outbound;
    }

    /// Creates both endpoints.
    public static Pair pair() {
        var host = new InMemoryTerminalPipe();
        return new Pair(host, host.peer());
    }

    /// Returns the other endpoint.
    public InMemoryTerminalPipe peer() { return new InMemoryTerminalPipe(outbound, inbound); }

    /// Receives the other side's character-grid changes.
    public void onResize(BiConsumer<Integer, Integer> listener) { inbound.listener = listener; }

    /// Delivers a grid resize.
    @Override public void resize(int columns, int rows) {
        @Nullable var callback = outbound.listener;
        if (callback != null) callback.accept(columns, rows);
    }

    /// Waits for input, EOF or interruption.
    @Override public int read(byte[] bytes, int offset, int length) throws IOException {
        return read(bytes, offset, length, -1);
    }

    /// Reads with an optional timeout. Zero polls and negative waits indefinitely.
    public int read(byte[] bytes, int offset, int length, int timeoutMillis) throws IOException {
        Objects.checkFromIndexSize(offset, length, bytes.length);
        if (length == 0) return 0;
        synchronized (inbound) {
            while (inbound.size == 0 && !inbound.closed) {
                if (timeoutMillis == 0) return 0;
                inbound.await(Math.max(timeoutMillis, 0));
                if (timeoutMillis > 0) timeoutMillis = 0;
            }
            if (inbound.size == 0) return -1;
            int n = Math.min(length, Math.min(inbound.size, inbound.data.length - inbound.head));
            System.arraycopy(inbound.data, inbound.head, bytes, offset, n);
            inbound.size -= n;
            inbound.head = (inbound.head + n) % inbound.data.length;
            inbound.notifyAll();
            return n;
        }
    }

    /// Applies bounded backpressure when a reader falls behind.
    @Override public void write(byte[] data, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, data.length);
        synchronized (outbound.writer) {
            synchronized (outbound) {
                while (length > 0) {
                    while (outbound.size == outbound.data.length && !outbound.closed) outbound.await(0);
                    if (outbound.closed) throw new IOException("Pipe closed");
                    int pos = (outbound.head + outbound.size) % outbound.data.length;
                    int n = Math.min(length, Math.min(outbound.data.length - outbound.size, outbound.data.length - pos));
                    System.arraycopy(data, offset, outbound.data, pos, n);
                    offset += n;
                    length -= n;
                    outbound.size += n;
                    outbound.notifyAll();
                }
            }
        }
    }

    /// Whether the other side can send more data.
    @Override public boolean isAlive() { return !inbound.closed; }

    /// A pipe has no process status.
    @Override public OptionalInt exitCode() { return OptionalInt.empty(); }

    /// Terminates both directions after draining buffered bytes.
    @Override public void close() { inbound.close(); outbound.close(); }

    /// One direction of the byte ring.
    @NotNullByDefault
    private static final class Channel {
        /// Serializes complete writes across waits for space.
        private final Object writer = new Object();
        /// Bounded unread bytes.
        private final byte[] data = new byte[65536];
        /// First unread byte and length.
        private int head, size;
        /// Terminal EOF.
        private volatile boolean closed;
        /// Receiver's optional resize hook.
        private volatile @Nullable BiConsumer<Integer, Integer> listener;

        /// Waits with stream-style interruption.
        private void await(int timeout) throws IOException {
            try { wait(timeout); }
            catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException();
            }
        }

        /// Releases sleeping readers and writers.
        private synchronized void close() { closed = true; notifyAll(); }
    }
}
