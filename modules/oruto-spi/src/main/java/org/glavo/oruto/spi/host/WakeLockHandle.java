package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Independent idle-inhibition request. Activity describes the lease, not OS policy.
@NotNullByDefault
public interface WakeLockHandle extends AutoCloseable {
    /// Requested inhibition level.
    WakeLockKind kind();
    /// Diagnostic reason.
    String reason();
    /// True until released or revoked by shutdown.
    boolean isActive();
    /// Releases this lease once.
    @Override void close();
}
