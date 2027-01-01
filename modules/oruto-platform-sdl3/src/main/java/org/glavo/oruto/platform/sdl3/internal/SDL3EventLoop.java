package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformAlarms;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Main-thread SDL pump with monotonic alarms and coalesced cross-thread work.
@NotNullByDefault
final class SDL3EventLoop implements HostEventLoop, AutoCloseable {
    /// SDL video thread.
    private final Thread owner = Thread.currentThread();
    /// Destination of native events.
    private final SDL3PlatformHost host;
    /// Work posted from arbitrary threads.
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    /// Only the owner mutates the heap.
    private final PlatformAlarms alarms = new PlatformAlarms();
    /// True while a wake notification is outstanding.
    private final AtomicBoolean wakeQueued = new AtomicBoolean();
    /// Shared for calls from worker threads.
    private final Arena arena = Arena.ofShared();
    /// Reusable user event.
    private final MemorySegment wake = arena.allocate(SDL3Layouts.EVENT);
    /// Reserved SDL type.
    private final int wakeType;
    /// Stops dispatch before teardown.
    private volatile boolean exit;

    /// Reserves a private wake type.
    SDL3EventLoop(SDL3PlatformHost host) {
        this.host = host;
        wakeType = host.sdl.registerEvents(1);
        if (wakeType == 0 || wakeType == -1) {
            arena.close();
            host.sdl.check(false);
        }
        wake.set(JAVA_INT, 0, wakeType);
    }

    /// Tests video-thread affinity.
    @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }

    /// Rejects calls from outside the video thread.
    void checkThread() {
        if (!isPlatformThread()) throw new IllegalStateException("Expected SDL video thread");
    }

    /// Posts work until shutdown begins.
    @Override public synchronized void post(Runnable task) {
        if (exit) return;
        tasks.add(task);
        wakeUp();
    }

    /// Installs an alarm on the owner thread.
    @Override public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        checkThread();
        if (exit) return () -> {};
        long first = alarms.first();
        var cancel = alarms.add(deadlineNanos, task);
        if (alarms.first() < first) wakeUp();
        return cancel;
    }

    /// Serializes push with teardown. SDL writes the event timestamp.
    @Override public synchronized void wakeUp() {
        if (arena.scope().isAlive() && wakeQueued.compareAndSet(false, true)) {
            if (!host.sdl.pushEvent(wake)) {
                wakeQueued.set(false);
                host.sdl.check(false);
            }
        }
    }

    /// Runs posted work and expired timers, including work posted by timers.
    private void drain() {
        while (!exit) {
            @Nullable Runnable task = tasks.poll();
            if (task == null) task = alarms.pollDue(System.nanoTime());
            if (task == null) return;
            task.run();
        }
    }

    /// Consumes internal notifications before routing host events.
    private void dispatch(MemorySegment event) {
        if (event.get(JAVA_INT, 0) != wakeType) host.dispatchEvent(event);
    }

    /// Sleeps indefinitely when no live deadline exists.
    @Override public void runLoop() {
        checkThread();
        try (var buffer = Arena.ofConfined()) {
            var event = buffer.allocate(SDL3Layouts.EVENT);
            while (!exit) {
                drain();
                while (!exit && host.sdl.pollEvent(event)) dispatch(event);
                drain();
                wakeQueued.set(false);
                if (!exit) java.util.List.copyOf(host.windows.values()).forEach(SDL3Surface::paint);
                if (exit || !tasks.isEmpty()) continue;
                long now = System.nanoTime();
                int timeout = alarms.limitTimeout(-1, now);
                for (var window : host.windows.values()) {
                    long surfaceWait = window.nextWaitTimeoutMillis(now);
                    if (surfaceWait >= 0L) {
                        int clamped = (int) Math.min(surfaceWait, Integer.MAX_VALUE);
                        timeout = timeout < 0 ? clamped : Math.min(timeout, clamped);
                    }
                }
                if (timeout < 0) {
                    host.sdl.check(host.sdl.waitEvent(event));
                    dispatch(event);
                } else if (timeout > 0 && host.sdl.waitEventTimeout(event, timeout)) {
                    dispatch(event);
                }
            }
        }
    }

    /// Interrupts an outstanding wait.
    @Override public void requestExit() {
        exit = true;
        wakeUp();
    }

    /// Stops accepting work before SDL unloads.
    @Override public synchronized void close() {
        exit = true;
        tasks.clear();
        alarms.clear();
        arena.close();
    }
}
