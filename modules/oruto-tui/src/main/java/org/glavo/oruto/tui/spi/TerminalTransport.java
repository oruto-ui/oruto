package org.glavo.oruto.tui.spi;

import java.io.IOException;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Byte-stream terminal I/O abstraction isolating TTY modes, blocking reads, and wakeups.
@SuppressWarnings("exports")
@NotNullByDefault
public interface TerminalTransport extends AutoCloseable {
    /// Current viewport dimensions in character cells.
    TerminalSize size();

    /// Color fidelity supported by this terminal endpoint.
    TerminalColorProfile colorProfile();

    /// Whether this transport is backed by an interactive TTY device.
    boolean isInteractiveTty();

    /// Switches input and output to raw virtual-terminal mode idempotently.
    void enterRawMode() throws IOException;

    /// Restores the original console or termios mode idempotently.
    void exitRawMode() throws IOException;

    /// Blocks until bytes arrive, {@code timeoutMillis} expires (returns {@code 0}),
    /// {@link #wakeup()} interrupts the wait (returns {@code 0}), or EOF is reached (returns {@code -1}).
    int read(byte[] buffer, int offset, int length, int timeoutMillis) throws IOException;

    /// Writes a UTF-8 ANSI frame atomically and flushes it to the terminal.
    void write(byte[] utf8Bytes, int offset, int length) throws IOException;

    /// Interrupts a blocked {@link #read} call immediately without busy waiting.
    void wakeup();

    /// Registers a listener notified when the terminal viewport resizes.
    default void onResize(@Nullable Consumer<TerminalSize> listener) {}

    /// Releases underlying descriptors and restores terminal mode if still active.
    @Override
    void close() throws IOException;
}
