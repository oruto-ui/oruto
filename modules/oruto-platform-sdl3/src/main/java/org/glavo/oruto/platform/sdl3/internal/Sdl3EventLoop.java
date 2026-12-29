package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Main-thread SDL pump with monotonic alarms and coalesced cross-thread work.
@NotNullByDefault
final class Sdl3EventLoop implements HostEventLoop, AutoCloseable {
    /// One cancellable deadline.
    @NotNullByDefault
    private record Alarm(long deadline, Runnable task, AtomicBoolean cancelled) {}

    /// SDL video thread.
    private final Thread owner = Thread.currentThread();
    /// Destination of native events.
    private final Sdl3PlatformHost host;
    /// Work posted from arbitrary threads.
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    /// Only the owner mutates the heap.
    private final PriorityQueue<Alarm> alarms = new PriorityQueue<>(Comparator.comparingLong(Alarm::deadline));
    /// True while a wake notification is outstanding.
    private final AtomicBoolean wakeQueued = new AtomicBoolean();
    /// Shared for calls from worker threads.
    private final Arena arena = Arena.ofShared();
    /// Reusable user event.
    private final MemorySegment wake = arena.allocate(Sdl3Layouts.EVENT);
    /// Reserved SDL type.
    private final int wakeType;
    /// Stops dispatch before teardown.
    private volatile boolean exit;

    /// Reserves a private wake type.
    Sdl3EventLoop(Sdl3PlatformHost host) {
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
        var alarm = new Alarm(deadlineNanos, task, new AtomicBoolean());
        alarms.add(alarm);
        if (alarms.peek() == alarm) wakeUp();
        return () -> alarm.cancelled.set(true);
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

    /// Skips cancelled deadlines without scheduling a wake for cancellation.
    private @Nullable Alarm next() {
        while (!alarms.isEmpty() && alarms.element().cancelled.get()) alarms.remove();
        return alarms.peek();
    }

    /// Runs posted work and expired timers, including work posted by timers.
    private void drain() {
        while (!exit) {
            @Nullable Runnable task = tasks.poll();
            if (task != null) {
                task.run();
                continue;
            }
            @Nullable Alarm alarm = next();
            if (alarm == null || alarm.deadline > System.nanoTime()) return;
            alarms.remove();
            if (!alarm.cancelled.get()) alarm.task.run();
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
            var event = buffer.allocate(Sdl3Layouts.EVENT);
            while (!exit) {
                drain();
                while (!exit && host.sdl.pollEvent(event)) dispatch(event);
                drain();
                wakeQueued.set(false);
                if (!exit) java.util.List.copyOf(host.windows.values()).forEach(Sdl3Surface::paint);
                if (exit || !tasks.isEmpty()) continue;
                @Nullable Alarm alarm = next();
                if (alarm == null) {
                    host.sdl.check(host.sdl.waitEvent(event));
                    dispatch(event);
                } else {
                    long left = alarm.deadline - System.nanoTime();
                    if (left <= 0) continue;
                    int ms = (int) Math.min(Integer.MAX_VALUE, 1 + (left - 1) / 1_000_000);
                    if (host.sdl.waitEventTimeout(event, ms)) dispatch(event);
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
