package org.glavo.oruto.spi.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Reclamation eligibility of a registered lifetime.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ResourceLivenessState {
    /// Pinned by a logical owner or cache.
    ACTIVE,
    /// Unpinned but held by a consumer or device.
    PENDING_RECLAMATION,
    /// Unpinned and no longer in use.
    RECLAIMABLE,
    /// Cleanup claimed exactly once, even on callback failure.
    RECLAIMED
}
