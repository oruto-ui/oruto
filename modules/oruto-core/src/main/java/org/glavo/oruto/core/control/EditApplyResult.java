package org.glavo.oruto.core.control;

import org.jetbrains.annotations.NotNullByDefault;

/// Outcome of a versioned text edit.
@SuppressWarnings("exports")
@NotNullByDefault
public enum EditApplyResult {
    /// All changes were accepted as one operation.
    APPLIED,
    /// This sequence number was already acknowledged.
    DUPLICATE_IGNORED,
    /// The edit was based on an obsolete document.
    REJECTED_STALE,
    /// The platform session is no longer active.
    REJECTED_INVALID_SESSION
}
