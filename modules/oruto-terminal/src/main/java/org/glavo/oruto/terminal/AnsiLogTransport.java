package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.terminal.spi.TerminalTransport;
import org.jetbrains.annotations.Nullable;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;

/// Read-only ANSI output. Append mode delivers synchronously, including on single-threaded hosts.
@SuppressWarnings("exports")
@NotNullByDefault
public final class AnsiLogTransport implements TerminalTransport {
    /// Optional stream consumed by the session reader.
    private final @Nullable InputStream source;
    /// Bytes appended before the session attaches.
    private final ByteArrayOutputStream initial = new ByteArrayOutputStream();
    /// Active event sink.
    private @Nullable Consumer<byte[]> output;
    /// Completion callback.
    private @Nullable Runnable eof;
    /// Whether the source has ended.
    private volatile boolean closed;

    /// Creates an appendable log.
    public AnsiLogTransport() { source = null; }

    /// Wraps a stream whose lifetime transfers to the session.
    private AnsiLogTransport(InputStream source) { this.source = source; }

    /// Creates a log backed by an owned, blocking stream.
    public static AnsiLogTransport fromInputStream(InputStream input) {
        return new AnsiLogTransport(Objects.requireNonNull(input));
    }

    /// Appends UTF-8 text.
    public void append(String text) { append(text.getBytes(UTF_8)); }

    /// Appends bytes, retaining partial terminal sequences across calls.
    public synchronized void append(byte[] bytes) {
        if (source != null || closed) throw new IllegalStateException("Log is not appendable");
        if (output == null) initial.writeBytes(bytes);
        else output.accept(bytes);
    }

    /// Delivers preloaded text once before new appends.
    @Override public synchronized boolean startPush(Consumer<byte[]> output, Runnable eof) {
        if (source != null) return false;
        if (this.output != null) throw new IllegalStateException("Log already attached");
        this.output = output;
        this.eof = eof;
        if (initial.size() > 0) output.accept(initial.toByteArray());
        initial.reset();
        if (closed) eof.run();
        return true;
    }

    /// Reads from an owned stream in pull mode.
    @Override public int read(byte[] bytes, int offset, int length) throws IOException {
        return source == null ? -1 : source.read(bytes, offset, length);
    }

    /// Guest input is ignored.
    @Override public void write(byte[] bytes, int offset, int length) {}

    /// Logs have no remote viewport.
    @Override public void resize(int columns, int rows) {}

    /// Whether more output can arrive.
    @Override public boolean isAlive() { return !closed; }

    /// Logs have no process status.
    @Override public OptionalInt exitCode() { return OptionalInt.empty(); }

    /// Stops delivery and releases the optional stream.
    @Override public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        if (source != null) source.close();
        if (eof != null) eof.run();
        output = null;
        eof = null;
    }
}
