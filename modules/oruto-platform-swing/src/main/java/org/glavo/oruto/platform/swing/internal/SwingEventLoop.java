package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.internal.PlatformAlarms;
import java.awt.EventQueue;
import javax.swing.Timer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Posts to the existing EDT and uses a single one-shot timer for pending deadlines.
@NotNullByDefault
public final class SwingEventLoop implements HostEventLoop, AutoCloseable {
    /// Deadlines in the System.nanoTime domain.
    private final PlatformAlarms alarms = new PlatformAlarms();
    /// Created only on the first scheduled callback.
    private @Nullable Timer timer;
    /// Suppresses callbacks already in the event queue.
    private volatile boolean closed;

    /// Attaches to Swing without entering another event loop.
    public SwingEventLoop() { check(); }

    /// Requires an EDT-owned operation.
    public static void check() {
        if (!EventQueue.isDispatchThread()) throw new IllegalStateException("Expected the Swing EDT");
    }

    /// Swing owns the platform thread.
    @Override public boolean isPlatformThread() { return EventQueue.isDispatchThread(); }

    /// Defers work by one EDT turn unless retired.
    @Override public void post(Runnable task) {
        if (!closed) EventQueue.invokeLater(() -> {
            if (!closed) task.run();
        });
    }

    /// Posted events already wake the EDT.
    @Override public void wakeUp() {}

    /// Registers a cancellable callback and updates the earliest wakeup.
    @Override public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        check();
        if (closed) return () -> {};
        var cancel = alarms.add(deadlineNanos, task);
        rearm();
        return () -> {
            check();
            cancel.run();
            rearm();
        };
    }

    /// Rounds up to whole milliseconds and leaves no idle timer.
    private void rearm() {
        int delay = alarms.limitTimeout(-1, System.nanoTime());
        if (closed || delay < 0) {
            if (timer != null) timer.stop();
            return;
        }
        if (timer == null) {
            timer = new Timer(0, event -> dispatch());
            timer.setRepeats(false);
        }
        timer.setInitialDelay(delay);
        timer.restart();
    }

    /// Executes deadlines in time order, including callbacks added during dispatch.
    private void dispatch() {
        try {
            while (!closed) {
                @Nullable var task = alarms.pollDue(System.nanoTime());
                if (task == null) break;
                task.run();
            }
        } finally {
            rearm();
        }
    }

    /// Whether the next deadline has armed the Swing timer.
    public boolean timerRunning() { return timer != null && timer.isRunning(); }

    /// Blocking would prevent Swing from dispatching events.
    @Override public void runLoop() {
        throw new UnsupportedOperationException("SwingPlatformHost runs on the existing Swing EDT. "
                + "Use OrutoSwingContext or OrutoApp.attachWindowless(...)");
    }

    /// Stops this adapter without terminating the Swing application.
    @Override public void requestExit() {
        closed = true;
        if (isPlatformThread()) close();
        else EventQueue.invokeLater(this::close);
    }

    /// Releases callbacks and cancels the timer on the EDT.
    @Override public void close() {
        check();
        closed = true;
        alarms.clear();
        rearm();
    }
}
