package org.glavo.oruto.core.host;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Mutable single-dispatch shutdown veto request delivered to {@link WindowManager#onShutdownRequested} listeners.
@NotNullByDefault
public final class ShutdownRequest {
    /// Reason triggering the shutdown request.
    private final ShutdownReason reason;
    /// Whether any listener vetoed this shutdown request.
    private boolean cancelled;

    /// Creates a shutdown request for the supplied {@code reason}.
    public ShutdownRequest(ShutdownReason reason) {
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /// Returns the reason shutdown was requested.
    public ShutdownReason reason() {
        return reason;
    }

    /// Vetoes the shutdown request so remaining windows stay open and the event loop keeps running.
    public void cancel() {
        cancelled = true;
    }

    /// Reports whether any listener cancelled this shutdown request.
    public boolean isCancelled() {
        return cancelled;
    }
}
