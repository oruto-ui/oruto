package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Idle behavior inhibited for the lifetime of a lease.
@NotNullByDefault
public enum WakeLockKind {
    /// Suppresses display idle and system sleep.
    DISPLAY,
    /// Suppresses system sleep but permits display blanking.
    SYSTEM
}
