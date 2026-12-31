package org.glavo.oruto.core.task;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls whether and when a background task suspends its enclosing {@code Suspense} boundary.
@NotNullByDefault
public enum SuspensePolicy {
    /// Never registers with any enclosing {@link SuspenseTracker}.
    NONE,
    /// Suspends only while running before the task's first terminal settlement
    /// ({@code SUCCEEDED}, {@code FAILED}, or {@code CANCELLED}); subsequent restarts stay live.
    INITIAL_ONLY,
    /// Suspends during every {@code running == true} interval for the owning scope's lifetime.
    ALWAYS
}
