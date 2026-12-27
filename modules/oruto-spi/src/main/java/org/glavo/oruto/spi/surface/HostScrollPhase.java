package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Phase of direct or system-driven scroll motion.
@SuppressWarnings("exports")
@NotNullByDefault
public enum HostScrollPhase {
    /// Stateless sample.
    NONE,
    /// Contact before movement.
    MAY_BEGIN,
    /// Start of a sequence.
    BEGAN,
    /// Ongoing movement or stationary contact.
    CHANGED,
    /// Normal completion, possibly without a delta.
    ENDED,
    /// Interrupted sequence, possibly without a delta.
    CANCELLED
}
