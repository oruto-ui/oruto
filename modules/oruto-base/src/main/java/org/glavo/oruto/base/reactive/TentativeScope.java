package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// A provisional attachment with rollback on uncommitted exit.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TentativeScope implements AutoCloseable {
    /// Child owned by the parent during both preparation and commit.
    private final EffectScope child;
    /// A committed child belongs to the parent until explicitly closed.
    private boolean committed;

    /// Created only by the owning parent.
    TentativeScope(EffectScope child) {
        this.child = child;
    }

    /// Returns the child used for provisional registrations.
    public EffectScope scope() {
        return child;
    }

    /// Keeps the attachment alive after this transaction closes.
    public EffectScope commit() {
        child.checkActive();
        committed = true;
        return child;
    }

    /// Releases every provisional registration unless committed.
    @Override
    public void close() {
        if (!committed) child.close();
    }
}
