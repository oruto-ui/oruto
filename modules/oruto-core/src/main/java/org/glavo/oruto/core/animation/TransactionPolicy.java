package org.glavo.oruto.core.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls how a subtree responds to animation transactions.
@SuppressWarnings("exports")
@NotNullByDefault
public enum TransactionPolicy {
    /// Inherits implicit transitions and suppression.
    INHERIT,
    /// Preserves local transitions and suppression while ignoring ambient animation specifications.
    IGNORE_IMPLICIT,
    /// Snaps both implicit and configured transitions.
    DISABLE_ALL
}
