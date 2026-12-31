package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared publication and subscription metadata. Values remain in typed subclasses.
@NotNullByDefault
abstract class Node {
    /// Affine writer graph.
    final ReactiveContext context = ReactiveContext.current();
    /// Creation order relative to nested guards.
    final long birth = ++context.sequence;
    /// Changes only when the published value changes.
    long version;
    /// Intrusive subscriber list, absent when no live observer needs this value.
    @Nullable Dependency first;
    /// Dependency link owned by the innermost active evaluation that read this node, or {@code null}.
    @Nullable Dependency activeLink;

    /// Validates writer and phase before any change.
    final void beforeWrite() {
        context.checkWrite(this, birth);
    }

    /// Pushes invalidation after updating the typed value.
    final void changed() {
        version++;
        context.publish(this);
    }

    /// Pulls before recording a version for the caller.
    final void read(boolean track) {
        context.checkThread();
        @Nullable Computation observer = context.tracker;
        try {
            pull();
        } catch (ReactiveCycleException ex) {
            throw ex;
        } catch (RuntimeException | Error ex) {
            if (track && observer != null) observer.observeFailed(this);
            throw ex;
        }
        if (track && observer != null) observer.observe(this);
    }

    /// Writable sources always have a current value.
    void pull() {}
}
