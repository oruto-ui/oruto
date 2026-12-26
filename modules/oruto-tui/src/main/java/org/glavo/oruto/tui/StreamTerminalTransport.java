package org.glavo.oruto.tui;

import org.glavo.oruto.tui.spi.TerminalColorProfile;
import org.glavo.oruto.tui.spi.TerminalSize;
import org.glavo.oruto.tui.spi.TerminalTransport;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Linker-free {@link TerminalTransport} backed by arbitrary byte streams (e.g., SSH channels or pipes).
@SuppressWarnings("exports")
@NotNullByDefault
public final class StreamTerminalTransport implements TerminalTransport {
    /// Underlying input stream.
    private final InputStream in;
    /// Underlying output stream.
    private final OutputStream out;
    /// Configured color fidelity.
    private final TerminalColorProfile colorProfile;
    /// Synchronizes input buffer, wakeup flag, and EOF state.
    private final ReentrantLock lock = new ReentrantLock();
    /// Signaled when input arrives, wakeup is requested, or the stream terminates.
    private final Condition readable = lock.newCondition();
    /// Synchronizes atomic output writes.
    private final Object writeLock = new Object();
    /// Buffered input bytes produced by the daemon reader thread.
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream(256);
    /// Current viewport size.
    private volatile TerminalSize size;
    /// Optional resize callback.
    private volatile @Nullable Consumer<TerminalSize> resizeListener;
    /// Background reader started lazily on the first blocking read.
    private @Nullable Thread readerThread;
    /// Pending wakeup signal consumed by {@link #read}.
    private boolean woken;
    /// True once EOF or stream failure occurs.
    private boolean eof;
    /// Optional read failure recorded by the reader thread.
    private @Nullable IOException readError;
    /// Prevents further I/O after close.
    private volatile boolean closed;

    /// Wraps {@code in} and {@code out} with explicit dimensions and color capability.
    public StreamTerminalTransport(InputStream in, OutputStream out, TerminalSize size,
                                   TerminalColorProfile colorProfile) {
        this.in = Objects.requireNonNull(in, "in");
        this.out = Objects.requireNonNull(out, "out");
        this.size = Objects.requireNonNull(size, "size");
        this.colorProfile = Objects.requireNonNull(colorProfile, "colorProfile");
    }

    /// Creates a fallback transport using standard input/output streams and environment-detected colors.
    public static StreamTerminalTransport stdio(TerminalSize size) {
        return new StreamTerminalTransport(System.in, System.out, size,
                TerminalColorProfile.detectFromEnvironment());
    }

    /// Updates the logical terminal dimensions and notifies any registered resize listener.
    public void updateSize(TerminalSize next) {
        size = Objects.requireNonNull(next, "next");
        @Nullable var listener = resizeListener;
        if (listener != null) listener.accept(next);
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
        return false;
    }

    @Override
    public void enterRawMode() {}

    @Override
    public void exitRawMode() {}

    @Override
    public int read(byte[] buffer, int offset, int length, int timeoutMillis) throws IOException {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (length == 0) return 0;
        ensureReaderStarted();
        long remainingNanos = timeoutMillis < 0 ? Long.MAX_VALUE : TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        lock.lock();
        try {
            while (pending.size() == 0 && !woken && !eof && !closed) {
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
                if (pending.size() == 0) return 0;
            }
            if (pending.size() > 0) {
                byte[] all = pending.toByteArray();
                int count = Math.min(length, all.length);
                System.arraycopy(all, 0, buffer, offset, count);
                pending.reset();
                if (count < all.length) {
                    pending.write(all, count, all.length - count);
                }
                return count;
            }
            if (readError != null) {
                IOException ex = readError;
                readError = null;
                throw ex;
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
    public void write(byte[] utf8Bytes, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, utf8Bytes.length);
        if (length == 0 || closed) return;
        synchronized (writeLock) {
            out.write(utf8Bytes, offset, length);
            out.flush();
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
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        wakeup();
        @Nullable Thread thread;
        lock.lock();
        try {
            thread = readerThread;
        } finally {
            lock.unlock();
        }
        if (thread != null) {
            thread.interrupt();
        }
        synchronized (writeLock) {
            out.flush();
        }
    }

    /// Starts the blocking input pump daemon on the first read so idle construction spawns zero threads.
    private void ensureReaderStarted() {
        lock.lock();
        try {
            if (readerThread != null || closed) return;
            Thread t = Thread.ofPlatform().daemon(true).name("oruto-tui-stream-in").start(this::pumpInput);
            readerThread = t;
        } finally {
            lock.unlock();
        }
    }

    /// Transfers bytes from the underlying blocking input stream into the condition-guarded queue.
    private void pumpInput() {
        byte[] chunk = new byte[1024];
        try {
            while (!closed) {
                int n = in.read(chunk);
                if (n < 0) {
                    lock.lock();
                    try {
                        eof = true;
                        readable.signalAll();
                    } finally {
                        lock.unlock();
                    }
                    return;
                }
                if (n > 0) {
                    lock.lock();
                    try {
                        pending.write(chunk, 0, n);
                        readable.signalAll();
                    } finally {
                        lock.unlock();
                    }
                }
            }
        } catch (IOException ex) {
            lock.lock();
            try {
                if (!closed) {
                    readError = ex;
                }
                eof = true;
                readable.signalAll();
            } finally {
                lock.unlock();
            }
        }
    }
}
