package org.glavo.oruto.spi.session;

import org.jetbrains.annotations.NotNullByDefault;

/// Representation of the next scene version.
@SuppressWarnings("exports")
@NotNullByDefault
public enum SyncDeliveryMode {
    /// Changes since the previous version.
    INCREMENTAL_DELTA,
    /// Net changes across skipped frames.
    COALESCED_DELTA,
    /// Self-contained scene replacement.
    FULL_SNAPSHOT
}
