package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Requested prominence of a user attention signal.
@NotNullByDefault
public enum AttentionUrgency {
    /// Brief notification.
    INFORMATIONAL,
    /// Persistent notification until focus returns.
    CRITICAL
}
