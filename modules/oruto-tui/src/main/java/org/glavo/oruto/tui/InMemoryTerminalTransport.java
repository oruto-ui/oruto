package org.glavo.oruto.tui;

import org.glavo.oruto.tui.spi.TerminalColorProfile;
import org.glavo.oruto.tui.spi.TerminalSize;
import org.glavo.oruto.tui.spi.TerminalTransport;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Deterministic in-memory {@link TerminalTransport} for headless testing and ANSI capture.
@SuppressWarnings("exports")
@NotNullByDefault
public final class InMemoryTerminalTransport implements TerminalTransport {
    /// Synchronizes input buffer, wakeup state, and frame captures.
    private final ReentrantLock lock = new ReentrantLock();
    /// Signaled when input is injected, wakeup is requested, or the transport closes.
    private final Condition readable = lock.newCondition();
    /// Queued inbound byte chunks.
    private final ByteArrayOutputStream input = new ByteArrayOutputStream(256);
    /// Accumulated outbound ANSI stream.
    private final ByteArrayOutputStream output = new ByteArrayOutputStream(4096);
    /// Individual write payloads captured as frames.
    private final List<byte[]> frames = new ArrayList<>();
    /// Configured color fidelity.
    private final TerminalColorProfile colorProfile;
    /// Current viewport size.
    private volatile TerminalSize size;
    /// Optional resize listener.
    private volatile @Nullable Consumer<TerminalSize> resizeListener;
    /// Whether raw mode is currently enabled.
    private volatile boolean rawMode;
    /// Pending wakeup flag consumed by {@link #read}.
    private boolean woken;
    /// True once EOF has been injected or transport closed.
    private boolean eof;
    /// True once closed.
    private volatile boolean closed;

    /// Creates a deterministic transport with {@link TerminalColorProfile#TRUECOLOR}.
    public InMemoryTerminalTransport(int columns, int rows) {
        this(new TerminalSize(columns, rows), TerminalColorProfile.TRUECOLOR);
    }

    /// Creates a deterministic transport with explicit dimensions and color capability.
    public InMemoryTerminalTransport(TerminalSize size, TerminalColorProfile colorProfile) {
        this.size = Objects.requireNonNull(size, "size");
        this.colorProfile = Objects.requireNonNull(colorProfile, "colorProfile");
    }

    /// Enqueues raw input bytes and wakes a blocked reader.
    public void injectInput(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        lock.lock();
        try {
            input.write(bytes, 0, bytes.length);
            readable.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /// Enqueues UTF-8 encoded input text (including ANSI escape sequences) and wakes a blocked reader.
    public void injectInput(String utf8) {
        injectInput(Objects.requireNonNull(utf8, "utf8").getBytes(StandardCharsets.UTF_8));
    }

    /// Signals EOF to any current or subsequent reader.
    public void injectEof() {
        lock.lock();
        try {
            eof = true;
            readable.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /// Simulates a terminal resize event and notifies the registered listener.
    public void resize(int columns, int rows) {
        TerminalSize next = new TerminalSize(columns, rows);
        size = next;
        @Nullable var listener = resizeListener;
        if (listener != null) {
            listener.accept(next);
        }
        wakeup();
    }

    /// Returns whether raw mode is currently active.
    public boolean isRawMode() {
        return rawMode;
    }

    /// Returns a copy of all emitted raw bytes so far.
    public byte[] capturedBytes() {
        lock.lock();
        try {
            return output.toByteArray();
        } finally {
            lock.unlock();
        }
    }

    /// Returns all emitted bytes decoded as UTF-8.
    public String capturedUtf8() {
        return new String(capturedBytes(), StandardCharsets.UTF_8);
    }

    /// Returns an immutable snapshot of each atomic write emitted so far.
    public @Unmodifiable List<String> capturedFramesUtf8() {
        lock.lock();
        try {
            var copy = new ArrayList<String>(frames.size());
            for (byte[] frame : frames) {
                copy.add(new String(frame, StandardCharsets.UTF_8));
            }
            return List.copyOf(copy);
        } finally {
            lock.unlock();
        }
    }

    /// Number of atomic writes captured so far.
    public int frameCount() {
        lock.lock();
        try {
            return frames.size();
        } finally {
            lock.unlock();
        }
    }

    /// Returns the most recently written UTF-8 frame, or an empty string if none were written.
    public String lastFrameUtf8() {
        lock.lock();
        try {
            if (frames.isEmpty()) return "";
            return new String(frames.getLast(), StandardCharsets.UTF_8);
        } finally {
            lock.unlock();
        }
    }

    /// Clears captured output bytes and frame history.
    public void clearOutput() {
        lock.lock();
        try {
            output.reset();
            frames.clear();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public TerminalSize size() {
        return size;
    }

    @Override
    public TerminalColorProfile colorProfile() {
        return colorProfile;
    }

    @Override
    public boolean isInteractiveTty() {
        return true;
    }

    @Override
    public void enterRawMode() {
        rawMode = true;
    }

    @Override
    public void exitRawMode() {
        rawMode = false;
    }

    @Override
    public int read(byte[] buffer, int offset, int length, int timeoutMillis) {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (length == 0) return 0;
        long remainingNanos = timeoutMillis < 0 ? Long.MAX_VALUE : TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        lock.lock();
        try {
            while (input.size() == 0 && !woken && !eof && !closed) {
                if (timeoutMillis == 0) return 0;
                if (timeoutMillis < 0) {
                    readable.await();
                } else {
                    if (remainingNanos <= 0L) return 0;
                    remainingNanos = readable.awaitNanos(remainingNanos);
                }
            }
            if (woken) {
                woken = false;
                if (input.size() == 0) return 0;
            }
            if (input.size() > 0) {
                byte[] all = input.toByteArray();
                int count = Math.min(length, all.length);
                System.arraycopy(all, 0, buffer, offset, count);
                input.reset();
                if (count < all.length) {
                    input.write(all, count, all.length - count);
                }
                return count;
            }
            return -1;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return 0;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void write(byte[] utf8Bytes, int offset, int length) {
        Objects.checkFromIndexSize(offset, length, utf8Bytes.length);
        if (length == 0) return;
        byte[] copy = new byte[length];
        System.arraycopy(utf8Bytes, offset, copy, 0, length);
        lock.lock();
        try {
            output.write(copy, 0, copy.length);
            frames.add(copy);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void wakeup() {
        lock.lock();
        try {
            woken = true;
            readable.signalAll();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void onResize(@Nullable Consumer<TerminalSize> listener) {
        resizeListener = listener;
    }

    @Override
    public void close() {
        lock.lock();
        try {
            closed = true;
            eof = true;
            rawMode = false;
            readable.signalAll();
        } finally {
            lock.unlock();
        }
    }
}
