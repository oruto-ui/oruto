package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.spi.internal.PlatformAlarms;
import org.glavo.oruto.spi.host.HostEventLoop;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.kms.internal.KMSCall.*;
import static org.glavo.oruto.platform.kms.internal.KMSLayouts.*;
import static java.lang.foreign.ValueLayout.*;

/// POSIX poll loop with a nonblocking self-pipe for cross-thread wakeups.
@NotNullByDefault
final class KMSEventLoop implements HostEventLoop, AutoCloseable {
    /// One-shot callbacks sharing the platform wait.
    private final PlatformAlarms alarms = new PlatformAlarms();
    /// Thread that opened the session.
    private final Thread owner = Thread.currentThread();
    /// Tasks posted from any thread.
    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    /// Wakeup, DRM, input and seat descriptors.
    private final MemorySegment descriptors;
    /// Native errno scratch.
    private final MemorySegment errno;
    /// Single byte for concurrent writes.
    private final MemorySegment signal;
    /// Wakeup drain storage.
    private final MemorySegment drain;
    /// Self-pipe read end.
    private final int reader;
    /// Self-pipe write end.
    private final int sender;
    /// Managed or direct session.
    private final KMSSession session;
    /// Event translator.
    private final KMSInput input;
    /// Optional evdev rotary encoder and remote reader sharing the poll set.
    private final KMSRotaryAndRemoteInput controllers;
    /// Full-screen event target.
    final KMSWindowSurface window;
    /// Exit requested by the client.
    private volatile boolean exit;
    /// Whether dispatch or a blocking wait still owns native storage.
    private boolean running;
    /// Host release deferred until all native calls have returned.
    private @Nullable Runnable onExit;
    /// Whether the pipe is retired.
    private boolean closed;
    /// Whether input and display polling are permitted.
    private boolean enabled = true;

    /// Allocates stable poll storage and both nonblocking wakeup descriptors.
    KMSEventLoop(Arena arena, KMSSession session, KMSScanout scanout, KMSInput input,
                 KMSRotaryAndRemoteInput controllers) {
        this.session = session;
        this.input = input;
        this.controllers = controllers;
        input.setRotaryAndRemoteInput(controllers);
        window = new KMSWindowSurface(this, scanout);
        descriptors = arena.allocate(POLL, 9);
        errno = arena.allocate(Linker.Option.captureStateLayout());
        signal = arena.allocate(1);
        drain = arena.allocate(256);
        var pair = arena.allocate(JAVA_INT, 2);
        if (pipe.result(pair) != 0) throw new IllegalStateException("Cannot open wakeup pipe");
        reader = pair.get(JAVA_INT, 0);
        sender = pair.get(JAVA_INT, 4);
        for (int fd : new int[]{reader, sender}) {
            if (fcntl.result(fd, 4, session.os.nonblock) < 0 || fcntl.result(fd, 2, 1) < 0) {
                close();
                throw new IllegalStateException("Cannot configure wakeup pipe");
            }
        }
        watch(0, reader);
        watch(3, session.fd());
    }

    /// Requests POLLIN, using a negative descriptor to omit a disabled source.
    private void watch(int slot, int fd) {
        descriptors.set(JAVA_INT, slot * 8L, fd);
        descriptors.set(JAVA_SHORT, slot * 8L + 4, (short) 1);
    }

    /// Treats disconnected sources as terminal rather than spinning on persistent errors.
    private boolean ready(int slot) {
        int bits = descriptors.get(JAVA_SHORT, slot * 8L + 6);
        if ((bits & 0x38) != 0) throw new IllegalStateException("Lost KMS poll source " + slot);
        return (bits & 1) != 0;
    }

    /// Returns whether the calling thread owns native event dispatch.
    @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }
    /// Schedules work and notifies the owner.
    @Override public void post(Runnable task) { tasks.add(task); wakeUp(); }
    /// A full pipe already carries a wakeup.
    @Override public synchronized void wakeUp() {
        if (!closed) write.length(sender, signal, 1L);
    }
    /// Interrupts even an indefinite poll.
    @Override public void requestExit() { exit = true; wakeUp(); }

    /// Registers a one-shot wakeup on the poll thread.
    @Override public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        if (!isPlatformThread()) throw new IllegalStateException("Expected KMS platform thread");
        if (exit || closed) return () -> {};
        return alarms.add(deadlineNanos, task);
    }

    /// Sleeps until input, paint or the earliest alarm.
    @Override public void runLoop() {
        if (!isPlatformThread()) throw new IllegalStateException("KMS loop requires the platform thread");
        synchronized (this) {
            if (running || closed) throw new IllegalStateException("KMS event loop unavailable");
            running = true;
        }
        try {
            dispatch();
        } finally {
            @Nullable Runnable cleanup;
            synchronized (this) {
                running = false;
                cleanup = onExit;
                onExit = null;
            }
            if (cleanup != null) cleanup.run();
        }
    }

    /// Wakes the loop and defers host cleanup if invoked inside a callback or during poll.
    synchronized boolean stop(Runnable cleanup) {
        requestExit();
        if (running) onExit = cleanup;
        return running;
    }

    /// Pumps native notifications until exit.
    private void dispatch() {
        while (!exit) {
            @Nullable Runnable task;
            while (!exit && (task = tasks.poll()) != null) task.run();
            if (exit) break;
            for (int i = 0; i < 256 && !exit && (task = alarms.pollDue(System.nanoTime())) != null; i++) task.run();
            if (exit) break;
            int timeout = alarms.limitTimeout(window.paint(), System.nanoTime());
            if (exit) break;
            watch(1, enabled && window.scanout.pending() ? window.scanout.display.fd : -1);
            watch(2, enabled ? input.fd() : -1);
            watch(4, enabled ? input.hotplugFd() : -1);
            int[] rotaryFds = enabled ? controllers.pollFds() : new int[0];
            int rotaryCount = Math.min(4, rotaryFds.length);
            for (int i = 0; i < 4; i++) {
                watch(5 + i, i < rotaryCount ? rotaryFds[i] : -1);
            }
            if (!waitReadable(errno, descriptors, 5 + rotaryCount, timeout)) continue;
            if (ready(0)) read.length(reader, drain, drain.byteSize());
            if (exit) break;
            if (ready(3)) session.dispatch(this::pause, this::resume);
            if (enabled && ready(1)) window.scanout.dispatch();
            if (enabled && ready(4)) input.dispatchHotplug();
            if (enabled && ready(2)) input.dispatch(window);
            if (enabled && rotaryCount > 0) {
                boolean anyReady = false;
                for (int i = 0; i < rotaryCount; i++) {
                    if (ready(5 + i)) { anyReady = true; break; }
                }
                if (anyReady) controllers.pollReady();
            }
        }
    }

    /// Pauses presentation before acknowledging the seat.
    private void pause() {
        enabled = false;
        try { window.activate(false); } finally { input.pause(window); }
    }

    /// Resumes presentation and input after reacquiring the VT.
    private void resume() {
        enabled = true;
        input.resume();
        window.activate(true);
    }

    /// Closes the self-pipe after the platform loop exits.
    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        alarms.clear();
        KMSCall.close.result(sender);
        KMSCall.close.result(reader);
    }
}
