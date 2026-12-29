package org.glavo.oruto.spi.surface;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional unbounded relative mouse input for a focused window.
@NotNullByDefault
public interface PointerLockCapability {
    /// Whether the lock is active.
    boolean isPointerLocked();
    /// Returns true for an active or asynchronously accepted request.
    boolean setPointerLocked(boolean locked);
    /// Receives activation and revocation including focus loss.
    default void setPointerLockListener(@Nullable Consumer<Boolean> listener) {}
}
