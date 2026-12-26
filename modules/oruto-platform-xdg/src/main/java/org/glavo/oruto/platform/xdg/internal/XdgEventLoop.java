package org.glavo.oruto.platform.xdg.internal;

import java.util.List;
import org.glavo.oruto.spi.host.HostEventLoop;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// Single writer blocked in poll until display traffic, a scheduled frame or an explicit wakeup.
@SuppressWarnings("restricted")
@NotNullByDefault
public final class XdgEventLoop implements HostEventLoop, AutoCloseable {
    /// Stable callback identities across nested display dispatch.
    @NotNullByDefault private record Watch(int fd, Runnable callback) {}
    /// Snapshot replaced only on subscription changes.
    private @Unmodifiable List<Watch> watches = java.util.List.of();

    /// Adds a readable descriptor on the platform thread.
    public void watchFd(int fd, Runnable callback) {
        check();
        if (fd < 0 || watches.stream().anyMatch(w -> w.fd == fd)) throw new IllegalArgumentException();
        var copy = new java.util.ArrayList<>(watches);
        copy.add(new Watch(fd, callback));
        watches = java.util.List.copyOf(copy);
    }

    /// Retires a descriptor before closing it.
    public void unwatchFd(int fd) {
        check();
        watches = watches.stream().filter(w -> w.fd != fd).toList();
    }

    /// Schedules a cancellable platform-thread deadline.
    Runnable scheduleAt(long time, Runnable callback) {
        check();
        var entry = new Deadline(time, callback);
        deadlines.add(entry);
        return () -> deadlines.remove(entry);
    }

    /// XDG LP64 libc contracts.
    static final @Unmodifiable Map<String, String> CALLS = Map.of("pipe", "ip", "fcntl", "iiii", "poll", "ipli",
            "read", "lipl", "write", "lipl", "close", "ii", "getuid", "i");
    /// Writer affinity.
    private final Thread owner = Thread.currentThread();
    /// Cross-thread wakeup storage.
    private final Arena arena = Arena.ofShared();
    /// POSIX calls scoped to this loop.
    private final XdgCall libc;
    /// Poll descriptor and cross-thread signaling descriptor.
    private final int wakeRead, wakeWrite;
    /// At most one byte may be outstanding.
    private final AtomicBoolean signaled = new AtomicBoolean();
    /// Constant payload distinct from the reader's scratch byte.
    private final MemorySegment one = arena.allocateFrom(JAVA_BYTE, (byte) 1);
    /// Pending work in publication order.
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    /// Requested frames only.
    private final PriorityQueue<Deadline> deadlines = new PriorityQueue<>();
    /// Connected protocol.
    private @Nullable XdgDisplay display;
    /// Failure observer.
    private @Nullable Consumer<Throwable> handler;
    /// Exit latch.
    private volatile boolean exiting;
    /// Prevents writes after descriptor retirement.
    private boolean closed;

    /// Scheduled presentation opportunity.
    @NotNullByDefault
    private record Deadline(long time, Runnable callback) implements Comparable<Deadline> {
        /// Earliest deadline first.
        @Override public int compareTo(Deadline other) { return Long.compare(time, other.time); }
    }

    /// Allocates the wake pipe.
    public XdgEventLoop() {
        try {
            libc = XdgCall.libc(CALLS);
            var pair = arena.allocate(8, 4);
            if (!libc.pipe(pair)) throw new IllegalStateException("Cannot create wake pipe");
            wakeRead = pair.get(JAVA_INT, 0);
            wakeWrite = pair.get(JAVA_INT, 4);
        } catch (RuntimeException | Error failure) {
            arena.close();
            throw failure;
        }
    }

    /// Attaches the successful protocol after automatic selection.
    public void attach(XdgDisplay display) { this.display = display; }
    /// Replaces the native exception observer.
    public void handler(@Nullable Consumer<Throwable> value) { handler = value; }

    /// Even a failing observer must not unwind into a C callback.
    public void report(Throwable failure) {
        try {
            if (handler != null) handler.accept(failure);
            else owner.getUncaughtExceptionHandler().uncaughtException(owner, failure);
        } catch (Throwable ignored) {
            // Last barrier at the native boundary.
        }
    }

    /// Checks the current writer.
    @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }

    /// Rejects foreign platform operations.
    public void check() {
        if (!isPlatformThread()) throw new IllegalStateException("Not on the XDG platform thread");
    }

    /// Publishes work before signaling the pipe.
    @Override public synchronized void post(Runnable task) {
        if (exiting || closed) return;
        tasks.add(task);
        wakeUp();
    }

    /// Coalesces concurrent wakeups until the reader drains the pipe.
    @Override public synchronized void wakeUp() {
        if (closed || !signaled.compareAndSet(false, true)) return;
        while (libc.transfer("write", wakeWrite, one, 1) < 0) {
            if (XdgCall.errno() != 4) {
                signaled.set(false);
                throw new IllegalStateException("Wake pipe write failed");
            }
        }
    }

    /// Requests an animation callback without arming an idle timer.
    public void schedule(long time, Runnable callback) {
        post(() -> deadlines.add(new Deadline(time, callback)));
    }

    /// Dispatches work queued before termination.
    @Override public synchronized void requestExit() {
        exiting = true;
        wakeUp();
    }

    /// Waits indefinitely unless a presentation is due.
    private int timeout() {
        if (exiting || !tasks.isEmpty()) return 0;
        if (deadlines.isEmpty()) return -1;
        long remaining = deadlines.element().time - System.nanoTime();
        return Math.clamp((remaining + 999999) / 1000000, 0, Integer.MAX_VALUE);
    }

    /// Pairs every successful prepare with dispatch, even on interruption or a task wakeup.
    @Override public void runLoop() {
        check();
        var driver = Objects.requireNonNull(display);
        try (var local = Arena.ofConfined()) {
            var fds = local.allocate(16, 4);
            var scratch = local.allocate(JAVA_BYTE);
            fds.set(JAVA_INT, 0, driver.fd());
            fds.set(JAVA_INT, 8, wakeRead);
            fds.set(JAVA_SHORT, 12, (short) 1);
            while (true) {
                for (int n = 0; n < 256; n++) {
                    @Nullable var task = tasks.poll();
                    if (task == null) break;
                    try { task.run(); }
                    catch (Throwable failure) { report(failure); }
                }
                if (exiting) {
                    if (tasks.isEmpty()) return;
                    continue;
                }
                while (!deadlines.isEmpty() && deadlines.element().time <= System.nanoTime()) {
                    try { deadlines.remove().callback.run(); }
                    catch (Throwable failure) { report(failure); }
                }
                boolean write = driver.prepare();
                var snapshot = watches;
                int count = 2 + snapshot.size();
                if (fds.byteSize() < 8L * count) {
                    fds = local.allocate(16L * count, 4);
                    fds.set(JAVA_INT, 0, driver.fd());
                    fds.set(JAVA_INT, 8, wakeRead);
                    fds.set(JAVA_SHORT, 12, (short) 1);
                }
                for (int i = 0; i < snapshot.size(); i++) {
                    fds.set(JAVA_INT, 16 + i * 8L, snapshot.get(i).fd);
                    fds.set(JAVA_SHORT, 20 + i * 8L, (short) 1);
                }
                int ready = -1, error = 0, events = 0;
                try {
                    fds.set(JAVA_SHORT, 4, (short) (write ? 5 : 1));
                    ready = libc.poll(fds, count, timeout());
                    if (ready < 0) error = XdgCall.errno();
                    else events = fds.get(JAVA_SHORT, 6);
                } finally {
                    driver.dispatch((events & 1) != 0, (events & 4) != 0);
                }
                if (ready < 0 && error != 4) throw new IllegalStateException("poll failed: " + error);
                if ((events & 56) != 0) throw new IllegalStateException("XDG display disconnected");
                for (int i = 0; ready > 0 && i < snapshot.size(); i++) {
                    var watch = snapshot.get(i);
                    if (fds.get(JAVA_SHORT, 22 + i * 8L) == 0 || snapshot != watches && !watches.contains(watch)) continue;
                    try { watch.callback.run(); }
                    catch (Throwable failure) { report(failure); }
                }
                if (ready > 0 && (fds.get(JAVA_SHORT, 14) & 1) != 0) {
                    while (libc.transfer("read", wakeRead, scratch, 1) < 0) {
                        if (XdgCall.errno() != 4) throw new IllegalStateException("Wake pipe read failed");
                    }
                    signaled.set(false);
                }
            }
        }
    }

    /// Closes both descriptors after excluding concurrent writers.
    @Override public synchronized void close() {
        check();
        if (closed) return;
        closed = exiting = true;
        tasks.clear();
        deadlines.clear();
        watches = java.util.List.of();
        libc.i("close", wakeRead);
        libc.i("close", wakeWrite);
        arena.close();
    }
}
