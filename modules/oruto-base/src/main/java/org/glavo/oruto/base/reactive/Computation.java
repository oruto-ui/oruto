package org.glavo.oruto.base.reactive;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pull validation in read order with dynamic dependency replacement.
@NotNullByDefault
abstract class Computation extends Node {
    /// Higher states dominate when distinct upstream paths converge.
    static final int CLEAN = 0, MAYBE_DIRTY = 1, DIRTY = 2;
    /// Initial evaluation always runs the supplier.
    int state = DIRTY;
    /// At most one link per distinct source regardless of repeated reads.
    private final IdentityHashMap<Node, Dependency> links = new IdentityHashMap<>(4);
    /// Latest invalidation origin while this computation awaits a pull.
    @Nullable Object cause;
    /// Read order of the preceding evaluation.
    private ArrayList<Dependency> inputs = new ArrayList<>(4);
    /// Fresh list reused across evaluations.
    private ArrayList<Dependency> collecting = new ArrayList<>(4);
    /// Monotonic dependency collection stamp.
    private long evaluation;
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
        for (var link : links.values()) {
            if (enabled) link.connect();
            else link.disconnect();
        }
    }

    /// Records each source once, preserving order for short-circuiting branch checks.
    final void observe(Node source) {
        record(source).version = source.version;
    }

    /// Records a source whose pull failed so a later recovery still triggers re-evaluation.
    final void observeFailed(Node source) {
        record(source).version = source.version - 1;
    }

    /// Links a source into the current evaluation without updating its observed version.
    private Dependency record(Node source) {
        @Nullable Dependency link = links.get(source);
        if (link == null) {
            link = new Dependency(source, this);
            links.put(source, link);
            if (watching) link.connect();
        }
        if (link.seen != evaluation) {
            collecting.add(link);
            link.seen = evaluation;
        }
        return link;
    }

    /// Pulling a changed condition first avoids evaluating an obsolete branch.
    private boolean inputChanged() {
        for (int i = 0; i < inputs.size(); i++) {
            var link = inputs.get(i);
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

    /// Replaces dependencies even if the callback fails, restoring the outer collector.
    private boolean collect() {
        evaluation++;
        @Nullable Computation previous = context.tracker;
        context.tracker = this;
        try {
            return evaluate();
        } finally {
            context.tracker = previous;
            for (int i = 0; i < inputs.size(); i++) {
                var link = inputs.get(i);
                if (link.seen == evaluation) continue;
                links.remove(link.source);
                if (watching) link.disconnect();
            }
            inputs.clear();
            var old = inputs;
            inputs = collecting;
            collecting = old;
        }
    }

    /// Drops all upstream dependency links and references immediately.
    final void clearDependencies() {
        if (watching) {
            watching = false;
            for (var link : links.values()) link.disconnect();
        }
        cause = null;
        links.clear();
        inputs.clear();
        collecting.clear();
    }

    /// Reports whether the derived value changed.
    abstract boolean evaluate();
}
