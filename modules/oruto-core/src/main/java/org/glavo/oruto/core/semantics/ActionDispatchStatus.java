package org.glavo.oruto.core.semantics;

import org.jetbrains.annotations.NotNullByDefault;

/// Outcome of an action checked against the current UI.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ActionDispatchStatus {
    /// Action completed.
    EXECUTED,
    /// Caller may not act.
    DENIED_PERMISSION,
    /// Identity has expired.
    REJECTED_STALE_TARGET,
    /// Target is unavailable.
    REJECTED_BLOCKED_OR_DISABLED,
    /// Operation or argument is not supported.
    UNSUPPORTED_ACTION
}
