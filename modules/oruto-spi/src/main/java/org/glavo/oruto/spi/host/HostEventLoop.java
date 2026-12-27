package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

import java.util.Objects;

/// Coordinates platform events and UI tasks on a shared thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface HostEventLoop {
    /// Whether the caller owns the platform loop.
    boolean isPlatformThread();

    /// Schedules work on the platform thread and wakes it if idle.
    void post(Runnable task);

    /// Schedules a one-shot callback at or after the deadline on [PlatformHost#nanoTime()].
    /// Schedule and cancel on the platform thread. Cancellation before execution suppresses delivery.
    /// Hosts without alarm support ignore the request. Idle loops must not poll periodically.
    default Runnable scheduleAt(long deadlineNanos, Runnable task) {
        Objects.requireNonNull(task);
        return () -> {};
    }

    /// Interrupts the current idle wait.
    void wakeUp();

    /// Processes events on the platform thread until exit is requested.
    void runLoop();

    /// Requests termination and wakes the loop.
    void requestExit();
}
