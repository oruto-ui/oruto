package org.glavo.oruto.core.layout;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Per-writer constraint solver. A retained measurement is independent of absolute placement.
@SuppressWarnings("exports")
@NotNullByDefault
public final class LayoutEngine {
    /// Installs the current participant in the host's phase-five capability stack.
    @FunctionalInterface
    @NotNullByDefault
    public interface Measurement {
        /// Invokes one final layout under the active mount's guard.
        LayoutMetrics measure(Widget widget, LayoutContext cx, BoxConstraints constraints);
    }

    /// Mount-local measurement and reuse keys.
    @NotNullByDefault
    static final class Entry {
        /// Last complete physical constraints before any local fixed-size override.
        BoxConstraints input = BoxConstraints.unbounded();
        /// Published box and optional baseline coordinates.
        LayoutMetrics metrics = LayoutMetrics.of(0, 0);
        /// Last placement relative to the parent.
        float x, y;
        /// Last absolute placement, refreshed even when measurement is reused.
        @Nullable LayoutGeometry geometry;
        /// Explicit fixed extent used to decide whether a parent needs new placement.
        @Nullable Size fixed;
        /// Last measured device scale.
        float scale;
        /// Parent alignment contract.
        boolean baseline;
        /// Can contain changes without changing parent measurements.
        boolean boundary;
        /// Propagated measurement and projection invalidations.
        boolean dirty = true, paint = true;
        /// Most recent final request and actual measurement.
        long requested, measured;
        /// Natural size memo, invalidated independently of boundary propagation.
        @Nullable IntrinsicKind kind;
        /// Per-pass distinct intrinsic limit.
        long probed;
        /// Natural contribution and cross-axis key.
        float natural, cross;
        /// Whether the last query depended on invalidated content below a boundary.
        boolean intrinsicDirty;
        /// The parent consumes a natural size independently of the final extent.
        boolean intrinsicConsumer;
    }

    /// Participants are kept only for the lifetime of their mounts.
    private final Map<Widget, Entry> entries = new IdentityHashMap<>();
    /// Host entry point for final measurement.
    private final Measurement measurement;
    /// Fault routing when a cached parent is absent from the measurement stack.
    private final BiConsumer<ErrorBoundary, RuntimeException> recovery;
    /// Schedules a continuation only after publication.
    private final Consumer<Widget> continuation;
    /// Distinguishes failed attempts as well as published frames.
    private long pass;
    /// Device scale of the active pass.
    private float scale = 1;
    /// Current lexical permission to measure children.
    private @Nullable LayoutContext active;
    /// Non-null only while reading precomputed intrinsic contributions.
    private @Nullable IntrinsicContext probeContext;
    /// Remaining budget for the entire pass.
    private int remaining;
    /// Initial budget at pass entry.
    private int budget;
    /// Per-frame upper bound on uncached intrinsic evaluations.
    private int maxIntrinsicSteps = 4096;
    /// Number of deterministic fallbacks in this pass.
    private int fallbacks;
    /// Prevents recursive entry from a custom participant.
    private boolean running;

    /// Connects layout to a host with scoped measurement and frame scheduling.
    public LayoutEngine(Measurement measurement, Consumer<Widget> continuation,
                        BiConsumer<ErrorBoundary, RuntimeException> recovery) {
        this.recovery = Objects.requireNonNull(recovery);
        this.measurement = Objects.requireNonNull(measurement);
        this.continuation = Objects.requireNonNull(continuation);
    }

    /// Sets the next frame's budget. Zero disables optional probes.
    public void setMaxIntrinsicSteps(int steps) {
        if (running || steps < 0) throw new IllegalArgumentException("Invalid intrinsic budget");
        maxIntrinsicSteps = steps;
    }

    /// Probes abandoned because of budget or conflicting constraints.
    public int intrinsicFallbackCount() {
        return fallbacks;
    }

    /// Number of uncached nodes charged against this pass's intrinsic budget.
    public int intrinsicSteps() {
        return budget - remaining;
    }

    /// True only during a participant's side-effect-free intrinsic aggregation.
    public boolean probing() {
        return probeContext != null;
    }

    /// Device pixels per logical unit.
    public float scaleFactor() {
        return scale;
    }

    /// Constraints supplied by the parent before local sizing, or null before the first layout.
    public @Nullable BoxConstraints lastConstraints(Widget node) {
        @Nullable Entry entry = entries.get(node);
        return entry == null || entry.geometry == null ? null : entry.input;
    }

    /// Most recent absolute geometry for this mount.
    public @Nullable LayoutGeometry geometry(Widget node) {
        @Nullable Entry entry = entries.get(node);
        return entry == null ? null : entry.geometry;
    }

    /// Number of final evaluations in the current pass.
    public int measureCount(Widget node) {
        @Nullable Entry entry = entries.get(node);
        return entry != null && entry.measured == pass ? 1 : 0;
    }

    /// Whether any descendant's painted result or placement may have changed.
    public boolean subtreePaintDirty(Widget node) {
        @Nullable Entry entry = entries.get(node);
        return entry == null || entry.paint;
    }

    /// New slots can first appear during the final measurement of a viewport.
    private Entry entry(Widget node) {
        var existing = entries.get(node);
        if (existing != null) return existing;
        return entries.computeIfAbsent(node, widget -> {
            widget.mountScope().onDispose(() -> entries.remove(widget));
            return new Entry();
        });
    }

    /// Bubbles geometry changes up to a stable boundary. Intrinsic dependencies go all the way up.
    private boolean prepare(Widget node) {
        Entry e = entry(node);
        @Nullable Size fixed = node.fixedSize();
        boolean resized = !Objects.equals(fixed, e.fixed);
        int flags = node.dirtyMask();
        e.dirty = resized || e.geometry == null || scale != e.scale
                || (flags & (DirtyDomain.LAYOUT.mask() | DirtyDomain.STRUCTURE.mask())) != 0;
        e.paint = e.dirty
                || (flags & (DirtyDomain.PAINT.mask() | DirtyDomain.STYLE.mask())) != 0;
        e.intrinsicDirty = e.dirty;
        for (int ci = 0, count = node.children().size(); ci < count; ci++) {
            var child = node.children().get(ci);
            e.dirty |= prepare(child);
            e.intrinsicDirty |= entry(child).intrinsicDirty;
        }
        if (e.intrinsicDirty) e.kind = null;
        return resized || e.dirty && (!e.boundary || e.baseline && node.exportsDynamicBaseline())
                || e.intrinsicDirty && e.intrinsicConsumer;
    }

    /// Measures a mounted tree and snaps shared edges from the root down.
    public void layout(Widget root, BoxConstraints constraints, float scaleFactor) {
        if (running) throw new IllegalStateException("Recursive layout");
        PixelSnapper.checkScale(scaleFactor);
        running = true;
        try {
            pass++;
            remaining = budget = maxIntrinsicSteps;
            fallbacks = 0;
            scale = scaleFactor;
            prepare(root);
            measure(root, constraints, false, true);
            placeTree(root, 0, 0);
        } finally {
            running = false;
        }
    }

    /// Replaces only the failed branch inside an already allocated projection slot.
    public void layoutReplacement(Widget replacement, LayoutGeometry slot) {
        if (running) throw new IllegalStateException("Recursive recovery");
        running = true;
        try {
            var bounds = slot.logicalBounds();
            prepare(replacement);
            measure(replacement, BoxConstraints.tight(bounds.size()), false, false);
            placeTree(replacement, bounds.x(), bounds.y());
            for (@Nullable Widget p = replacement.parent(); p != null; p = p.parent()) entry(p).paint = true;
        } finally {
            running = false;
        }
    }

    /// Rejects borrowed contexts, cross-tree requests and nested trial measurement.
    void check(LayoutContext cx, Widget owner, Widget child) {
        if (active != cx || probeContext != null || child.parent() != owner || !child.isMounted()) {
            throw new IllegalStateException("Inactive context or unrelated child");
        }
    }

    /// Only a viewport may request deferred work during layout.
    void defer(LayoutContext cx, Widget owner) {
        if (active != cx || probeContext != null || !owner.isViewportClipBoundary()) {
            throw new IllegalStateException("Not an active viewport");
        }
        continuation.accept(owner);
    }

    /// Checks that a participant placed only children it measured.
    Entry measured(Widget child) {
        Entry state = entry(child);
        if (state.requested != pass) throw new IllegalStateException("Unmeasured child");
        return state;
    }

    /// Resolves one final size or reuses an equivalent earlier measurement.
    LayoutMetrics measure(Widget node, BoxConstraints input, boolean baseline, boolean root) {
        Entry e = entry(node);
        if (e.requested == pass) throw new IllegalStateException("Duplicate final layout");
        e.requested = pass;
        if (!e.dirty && input.equals(e.input) && baseline == e.baseline && scale == e.scale) return e.metrics;
        e.measured = pass;
        @Nullable Size fixed = node.fixedSize();
        var constraints = fixed == null ? input : BoxConstraints.tight(input.constrain(fixed));
        @Nullable LayoutContext parent = active;
        for (int ci = 0, count = node.children().size(); ci < count; ci++) entry(node.children().get(ci)).intrinsicConsumer = false;
        active = new LayoutContext(this, node, baseline);
        try {
            var result = measurement.measure(node, active, constraints);
            if (result.width() < constraints.minWidth() || result.width() > constraints.maxWidth()
                    || result.height() < constraints.minHeight() || result.height() > constraints.maxHeight()) {
                throw new IllegalStateException("Measurement outside constraints: " + result + " in " + constraints);
            }
            for (int ci = 0, count = node.children().size(); ci < count; ci++) measured(node.children().get(ci));
            e.input = input;
            e.fixed = fixed;
            e.baseline = baseline;
            e.scale = scale;
            e.metrics = result;
            e.boundary = (root || constraints.isTight() || node.isViewportClipBoundary())
                    && (!baseline || !node.exportsDynamicBaseline());
            return result;
        } finally {
            active = parent;
        }
    }

    /// Repositions clean subtrees and visits dirty boundaries whose parents reused their sizes.
    private boolean placeTree(Widget node, float left, float top) {
        Entry e = entry(node);
        if (e.requested != pass && e.dirty) measure(node, e.input, e.baseline, false);
        var metrics = e.metrics;
        var previous = e.geometry == null ? null : e.geometry.logicalBounds();
        if (previous == null || left != previous.x() || top != previous.y()
                || metrics.width() != previous.width() || metrics.height() != previous.height() || e.measured == pass) {
            var bounds = new Rect(left, top, metrics.width(), metrics.height());
            var device = PixelSnapper.snap(bounds, scale);
            var geometry = new LayoutGeometry(bounds, PixelSnapper.toLogical(device, scale), device, metrics, e.boundary);
            e.paint |= !geometry.equals(e.geometry);
            e.geometry = geometry;
        }
        if (node.isViewportClipBoundary()) left = top = 0;
        try {
            for (int ci = 0, count = node.children().size(); ci < count; ci++) {
                var child = node.children().get(ci);
                Entry c = entry(child);
                e.paint |= placeTree(child, left + c.x, top + c.y);
            }
        } catch (RuntimeException failure) {
            if (!(node instanceof ErrorBoundary boundary)) throw failure;
            recovery.accept(boundary, failure);
            try {
                var child = node.children().getFirst();
                measure(child, BoxConstraints.tight(e.geometry.logicalBounds().size()), false, false);
                placeTree(child, left, top);
                e.paint = true;
            } catch (RuntimeException rejected) {
                recovery.accept(boundary, rejected);
                throw rejected;
            }
        }
        return e.paint;
    }

    /// Iterative postorder cursor. Only one cross-axis constraint is propagated.
    @NotNullByDefault
    private static final class Probe {
        /// Current subtree.
        final Widget node;
        /// Transposed at an orthogonal boundary.
        final IntrinsicKind kind;
        /// Next direct child, or -1 before checking the memo.
        int index = -1;

        /// Starts at the root of a contribution.
        Probe(Widget node, IntrinsicKind kind) {
            this.node = node;
            this.kind = kind;
        }
    }

    /// Converts a requested physical dimension to the child's writing axes.
    private static IntrinsicKind local(Widget parent, Widget child, IntrinsicKind kind) {
        boolean vertical = parent.environment().get(Environment.WRITING_MODE).isVertical();
        if (vertical == child.environment().get(Environment.WRITING_MODE).isVertical()) return kind;
        return switch (kind) {
            case MAX_INLINE -> IntrinsicKind.MAX_BLOCK;
            case MIN_INLINE -> IntrinsicKind.MIN_BLOCK;
            case MIN_BLOCK -> IntrinsicKind.MIN_INLINE;
            case MAX_BLOCK -> IntrinsicKind.MAX_INLINE;
        };
    }

    /// A depleted probe falls back to zero preferred extent and leaves final sizing to the parent.
    float probe(Widget child, IntrinsicKind kind, float cross) {
        if (!(cross >= 0)) throw new IllegalArgumentException("Invalid intrinsic cross constraint");
        entry(child).intrinsicConsumer = true;
        var work = new ArrayDeque<Probe>();
        work.push(new Probe(child, Objects.requireNonNull(kind)));
        while (!work.isEmpty()) {
            var step = work.peek();
            var e = entry(step.node);
            var children = step.node.children();
            if (step.index < 0) {
                if (e.kind == step.kind && e.cross == cross) {
                    work.pop();
                    continue;
                }
                if (remaining == 0 || e.probed == pass || e.requested == pass) {
                    fallbacks++;
                    return 0;
                }
                remaining--;
                step.index = 0;
            }
            @Nullable Size fixed = step.node.fixedSize();
            if (fixed == null && !step.node.isViewportClipBoundary() && step.index < children.size()) {
                var next = children.get(step.index++);
                work.push(new Probe(next, local(step.node, next, step.kind)));
                continue;
            }
            e.probed = pass;
            probeContext = new IntrinsicContext(this, step.node, step.kind, cross);
            try {
                boolean inline = step.kind == IntrinsicKind.MIN_INLINE || step.kind == IntrinsicKind.MAX_INLINE;
                float value = fixed == null ? step.node.computeIntrinsic(probeContext, step.kind, cross)
                        : inline != probeContext.writingMode().isVertical() ? fixed.width() : fixed.height();
                if (!(value >= 0) || !Float.isFinite(value)) throw new IllegalStateException("Invalid intrinsic size");
                e.natural = value;
                e.kind = step.kind;
                e.cross = cross;
            } finally {
                probeContext = null;
            }
            work.pop();
        }
        return entry(child).natural;
    }

    /// Only already-aggregated children are visible to this intrinsic callback.
    float contribution(IntrinsicContext context, Widget owner, Widget child) {
        if (context != probeContext || child.parent() != owner) {
            throw new IllegalStateException("Invalid intrinsic child");
        }
        return entry(child).natural;
    }
}
