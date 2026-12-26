package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;

/// A writer-thread animation advanced only during reactive propagation.
@SuppressWarnings("exports")
@NotNullByDefault
public interface FrameTicker {
    /// Whether the host needs another frame.
    boolean isActive();

    /// Advances at the supplied monotonic timestamp.
    void tick(long frameTimeNanos);
}
