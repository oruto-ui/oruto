package org.glavo.oruto.core.adorner;

import org.jetbrains.annotations.NotNullByDefault;

/// Idempotent registration handle for a paint or interactive widget adorner.
@NotNullByDefault
public interface AdornerHandle extends AutoCloseable {
    /// Removes the adorner registration idempotently.
    @Override
    void close();

    /// Requests repaint or geometry synchronization of the adorner layer without dirtying the target's layout.
    void invalidate();
}
