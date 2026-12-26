package org.glavo.oruto.platform.web;

import org.glavo.oruto.spi.host.HostEventLoop;
import java.util.concurrent.LinkedBlockingQueue;
import org.jetbrains.annotations.NotNullByDefault;

/// Single writer. No periodic timer or network work runs on an idle loop.
@NotNullByDefault
final class WebEventLoop implements HostEventLoop {
    /// Thread that constructed the host.
    private final Thread owner = Thread.currentThread();
    /// Work submitted by transport readers and UI producers.
    private final LinkedBlockingQueue<Runnable> tasks = new LinkedBlockingQueue<>();
    /// Termination is independent of queued work.
    private volatile boolean exiting;

    /// Rejects writes to a different host thread.
    void check() {
        if (!isPlatformThread()) throw new IllegalStateException("Not the platform thread");
    }

    /// Whether this caller owns the queue.
    @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }

    /// Posts an event unless shutdown has started.
    @Override public void post(Runnable task) { if (!exiting) tasks.add(task); }

    /// Unblocks an idle writer.
    @Override public void wakeUp() { tasks.add(() -> {}); }

    /// Processes posted tasks in arrival order.
    @Override public void runLoop() {
        check();
        try {
            while (!exiting) tasks.take().run();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /// Requests shutdown from any thread.
    @Override public void requestExit() {
        exiting = true;
        wakeUp();
    }
}
