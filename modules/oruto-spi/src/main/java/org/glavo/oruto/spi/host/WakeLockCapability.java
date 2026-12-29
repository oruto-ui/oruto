package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Host-scoped idle inhibition subject to platform policy.
@NotNullByDefault
public interface WakeLockCapability {
    /// Acquires one independent lease with a nonblank diagnostic reason.
    WakeLockHandle acquire(WakeLockKind kind, String reason);
}
