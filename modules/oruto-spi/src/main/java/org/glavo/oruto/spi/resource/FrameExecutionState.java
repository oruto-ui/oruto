package org.glavo.oruto.spi.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Consumer progress independent of device fence completion.
@SuppressWarnings("exports")
@NotNullByDefault
public enum FrameExecutionState {
    /// Holding a lease while awaiting submission.
    APPLIED,
    /// Skipped before submission.
    SUPERSEDED,
    /// Submitted to a device queue.
    SUBMITTED,
    /// Presentation released the lease.
    PRESENTED,
    /// Cancelled or disconnected.
    ABORTED
}
