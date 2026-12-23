package cloud.oruto.platform.linux.internal;

import cloud.oruto.spi.host.HostEventLoop;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// Single writer blocked in poll until display traffic, a scheduled frame or an explicit wakeup.
@SuppressWarnings("restricted")
@NotNullByDefault
public final class LinuxEventLoop implements HostEventLoop, AutoCloseable {
    /// Linux LP64 libc contracts.
    static final @Unmodifiable Map<String, String> CALLS = Map.of("eventfd", "iii", "poll", "ipli",
            "read", "lipl", "write", "lipl", "close", "ii", "__errno_location", "p");
    /// Writer affinity.
    private final Thread owner = Thread.currentThread();
    /// Cross-thread wakeup storage.
    private final Arena arena = Arena.ofShared();
    /// POSIX calls scoped to this loop.
    private final LinuxCall libc;
    /// Native event counter.
    private final int wake;
    /// Constant increment, never shared with the read destination.
    private final MemorySegment one = arena.allocateFrom(JAVA_LONG, 1L);
    /// Pending work in publication order.
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    /// Requested frames only.
    private final PriorityQueue<Deadline> deadlines = new PriorityQueue<>();
    /// Connected protocol.
    private @Nullable LinuxDisplay display;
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

    /// Allocates a nonblocking close-on-exec counter.
    public LinuxEventLoop() {
        try {
            libc = new LinuxCall("libc.so.6", arena, CALLS);
            wake = libc.i("eventfd", 0, 0x80800);
            if (wake < 0) throw new IllegalStateException("Cannot create eventfd");
        } catch (RuntimeException | Error failure) {
            arena.close();
            throw failure;
        }
    }

    /// Attaches the successful protocol after automatic selection.
    public void attach(LinuxDisplay display) { this.display = display; }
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
        if (!isPlatformThread()) throw new IllegalStateException("Not on the Linux platform thread");
    }

    /// Publishes work before signaling the counter.
    @Override public synchronized void post(Runnable task) {
        if (exiting || closed) return;
        tasks.add(task);
        wakeUp();
    }

    /// Returns the calling thread's last POSIX error.
    private int errno() { return libc.p("__errno_location").reinterpret(4).get(JAVA_INT, 0); }

    /// Coalesces writes in the kernel. A saturated counter is already readable.
    @Override public synchronized void wakeUp() {
        if (closed) return;
        while (libc.l("write", wake, one, 8) < 0) {
            int error = errno();
            if (error == 11) break;
            if (error != 4) throw new IllegalStateException("eventfd write failed: " + error);
        }
    }

    /// Requests an animation callback without arming an idle timer.
    void schedule(long time, Runnable callback) {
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
            var count = local.allocate(JAVA_LONG);
            fds.set(JAVA_INT, 0, driver.fd());
            fds.set(JAVA_INT, 8, wake);
            fds.set(JAVA_SHORT, 12, (short) 1);
            while (true) {
                for (int n = 0; n < 256; n++) {
                    @Nullable var task = tasks.poll();
                    if (task == null) break;
                    task.run();
                }
                if (exiting) {
                    if (tasks.isEmpty()) return;
                    continue;
                }
                while (!deadlines.isEmpty() && deadlines.element().time <= System.nanoTime()) {
                    deadlines.remove().callback.run();
                }
                boolean write = driver.prepare();
                int ready = -1, error = 0, events = 0;
                try {
                    fds.set(JAVA_SHORT, 4, (short) (write ? 5 : 1));
                    ready = libc.i("poll", fds, 2, timeout());
                    if (ready < 0) error = errno();
                    else events = fds.get(JAVA_SHORT, 6);
                } finally {
                    driver.dispatch((events & 1) != 0, (events & 4) != 0);
                }
                if (ready < 0 && error != 4) throw new IllegalStateException("poll failed: " + error);
                if ((events & 56) != 0) throw new IllegalStateException("Linux display disconnected");
                if (ready > 0 && (fds.get(JAVA_SHORT, 14) & 1) != 0) libc.l("read", wake, count, 8);
            }
        }
    }

    /// Closes the eventfd after excluding concurrent writers.
    @Override public synchronized void close() {
        check();
        if (closed) return;
        closed = exiting = true;
        tasks.clear();
        deadlines.clear();
        libc.i("close", wake);
        arena.close();
    }
}
