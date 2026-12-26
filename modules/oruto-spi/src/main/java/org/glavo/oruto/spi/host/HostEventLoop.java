package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Coordinates platform events and UI tasks on a shared thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface HostEventLoop {
    /// Whether the caller owns the platform loop.
    boolean isPlatformThread();

    /// Schedules work on the platform thread and wakes it if idle.
    void post(Runnable task);

    /// Interrupts the current idle wait.
    void wakeUp();

    /// Processes events on the platform thread until exit is requested.
    void runLoop();

    /// Requests termination and wakes the loop.
    void requestExit();
}
