package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pull validation in read order with dynamic dependency replacement over an intrusive
/// orthogonal doubly-linked list (zero auxiliary map or list allocations per node).
@NotNullByDefault
abstract class Computation extends Node {
    /// Higher states dominate when distinct upstream paths converge.
    static final int CLEAN = 0, MAYBE_DIRTY = 1, DIRTY = 2;
    /// Initial evaluation always runs the supplier.
    int state = DIRTY;
    /// Latest invalidation origin while this computation awaits a pull.
    @Nullable Object cause;
    /// First and last dependency links in read order.
    private @Nullable Dependency depsHead, depsTail;
    /// Last dependency accepted during the active {@link #collect()} pass.
    private @Nullable Dependency depsCursor;
    /// True while {@link #collect()} holds {@link Node#activeLink} entries on upstream sources.
    private boolean collectingActive;
    /// True if {@link #clearDependencies()} ran during the active {@link #collect()} pass.
    private boolean clearedDuringCollect;
    /// Source revision at last validation, for disconnected nodes.
    private long revision;
    /// Whether a live effect reaches this computation.
    private boolean watching;
    /// Includes both validation and supplier execution.
    private boolean evaluating;
    /// A failed computation has no usable cached result until the next successful pull.
    private boolean failed;

    /// Only live effects keep upstream subscriptions reachable from sources.
    final void watch(boolean enabled) {
        watching = enabled;
        for (@Nullable Dependency link = depsHead; link != null; link = link.nextDep) {
            if (enabled) link.connect();
            else link.disconnect();
        }
    }

    /// Records each source once, preserving order for short-circuiting branch checks.
    final void observe(Node source) {
        if (clearedDuringCollect) return;
        record(source).version = source.version;
    }

    /// Records a source whose pull failed so a later recovery still triggers re-evaluation.
    final void observeFailed(Node source) {
        if (clearedDuringCollect) return;
        record(source).version = source.version - 1;
    }

    /// Links a source in read order with O(1) deduplication via {@link Node#activeLink}
    /// and a 1-step lookahead for single-deleted or swapped dependencies.
    private Dependency record(Node source) {
        @Nullable Dependency existing = source.activeLink;
        if (existing != null && existing.observer == this) {
            return existing;
        }

        @Nullable Dependency next = depsCursor == null ? depsHead : depsCursor.nextDep;
        Dependency link;
        if (next != null && next.source == source) {
            // Fast path 1: exact read-order reuse (zero allocation, zero relink).
            link = next;
            depsCursor = link;
        } else if (next != null && next.nextDep != null && next.nextDep.source == source) {
            // Fast path 2: 1-step lookahead for single-deleted dependency or adjacent swap.
            link = next.nextDep;
            moveAfterTail(next);
            depsCursor = link;
        } else {
            // Insert before `next` so remaining tail links still match Fast path 1.
            link = new Dependency(source, this);
            insertAfterCursor(link);
            if (watching) link.connect();
        }

        link.prevActiveLink = source.activeLink;
        source.activeLink = link;
        return link;
    }

    /// Moves a skipped dependency (strictly before {@link #depsTail}) to the tail for deferred trimming.
    private void moveAfterTail(Dependency skipped) {
        @Nullable Dependency prev = skipped.prevDep;
        Dependency after = skipped.nextDep;
        if (prev != null) prev.nextDep = after;
        else depsHead = after;
        assert after != null;
        after.prevDep = prev;
        Dependency tail = depsTail;
        assert tail != null;
        tail.nextDep = skipped;
        skipped.prevDep = tail;
        skipped.nextDep = null;
        depsTail = skipped;
    }

    /// Inserts {@code link} immediately after {@link #depsCursor} and advances the cursor to {@code link}.
    private void insertAfterCursor(Dependency link) {
        if (depsCursor == null) {
            link.prevDep = null;
            link.nextDep = depsHead;
            if (depsHead != null) depsHead.prevDep = link;
            else depsTail = link;
            depsHead = link;
        } else {
            @Nullable Dependency after = depsCursor.nextDep;
            link.prevDep = depsCursor;
            link.nextDep = after;
            depsCursor.nextDep = link;
            if (after != null) after.prevDep = link;
            else depsTail = link;
        }
        depsCursor = link;
    }

    /// Pulling a changed condition first avoids evaluating an obsolete branch.
    private boolean inputChanged() {
        for (@Nullable Dependency link = depsHead; link != null; link = link.nextDep) {
            try {
                link.source.pull();
            } catch (ReactiveCycleException ex) {
                throw ex;
            } catch (RuntimeException | Error ex) {
                // Re-run evaluate() so a downstream catch block can recover from upstream failures.
                return true;
            }
            if (link.source.version != link.version) return true;
        }
        return false;
    }

    /// Settles upstream versions before exposing a cached value.
    @Override
    final void pull() {
        if (evaluating) throw new ReactiveCycleException();
        if (!failed && state == CLEAN && (watching || revision == context.revision)) return;
        evaluating = true;
        try {
            if (failed || state == DIRTY || inputChanged()) {
                if (collect()) version++;
            }
            failed = false;
            revision = context.revision;
            state = CLEAN;
        } catch (RuntimeException | Error ex) {
            // Keep the node retryable and let the next write propagate a fresh invalidation.
            state = CLEAN;
            failed = true;
            throw ex;
        } finally {
            cause = null;
            evaluating = false;
        }
    }

    /// Replaces dependencies even if the callback fails, restoring the outer collector and activeLink stack.
    private boolean collect() {
        @Nullable Computation previous = context.tracker;
        context.tracker = this;
        depsCursor = null;
        collectingActive = true;
        clearedDuringCollect = false;
        try {
            return evaluate();
        } finally {
            context.tracker = previous;
            finishCollect();
        }
    }

    /// Restores {@link Node#activeLink} in LIFO order and disconnects stale links strictly after {@link #depsCursor}.
    private void finishCollect() {
        for (@Nullable Dependency link = depsCursor; link != null; link = link.prevDep) {
            if (link.source.activeLink == link) {
                link.source.activeLink = link.prevActiveLink;
            }
            link.prevActiveLink = null;
        }
        @Nullable Dependency stale = depsCursor == null ? depsHead : depsCursor.nextDep;
        if (depsCursor == null) {
            depsHead = null;
            depsTail = null;
        } else {
            depsCursor.nextDep = null;
            depsTail = depsCursor;
        }
        depsCursor = null;
        collectingActive = false;
        clearedDuringCollect = false;
        while (stale != null) {
            @Nullable Dependency nextStale = stale.nextDep;
            stale.prevDep = null;
            stale.nextDep = null;
            if (watching) stale.disconnect();
            stale = nextStale;
        }
    }

    /// Drops all upstream dependency links and references immediately, honoring active collection state.
    final void clearDependencies() {
        if (collectingActive) {
            clearedDuringCollect = true;
            for (@Nullable Dependency link = depsCursor; link != null; link = link.prevDep) {
                if (link.source.activeLink == link) {
                    link.source.activeLink = link.prevActiveLink;
                }
                link.prevActiveLink = null;
            }
        }
        boolean wasWatching = watching;
        watching = false;
        cause = null;
        @Nullable Dependency link = depsHead;
        depsHead = null;
        depsTail = null;
        depsCursor = null;
        while (link != null) {
            @Nullable Dependency next = link.nextDep;
            link.prevDep = null;
            link.nextDep = null;
            if (wasWatching) link.disconnect();
            link = next;
        }
    }

    /// Reports whether the derived value changed.
    abstract boolean evaluate();
}
