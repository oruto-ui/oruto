package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Lifetime of a recognizer in a single pointer sequence.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GestureArenaState {
    /// Collecting candidates along the dispatched press routes.
    OPEN,
    /// Waiting for a decision, possibly beyond release.
    PENDING,
    /// The winner owns the remaining samples.
    ACTIVE,
    /// The candidate withdrew, lost or finished.
    ENDED
}
