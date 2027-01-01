package org.glavo.oruto.core.layout;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Per-writer constraint solver. A retained measurement is independent of absolute placement.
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
        /// Pending measurement and boundary queue membership.
        boolean dirty = true, queued;
        /// Most recent final request and actual measurement.
        long requested, measured;
        /// Last pass after which intrinsic invalidation reached the ancestors.
        long invalidated = -1;
        /// Natural size memo, invalidated independently of boundary propagation.
        @Nullable IntrinsicKind kind;
        /// Per-pass distinct intrinsic limit.
        long probed;
        /// Natural contribution and cross-axis key.
        float natural, cross;
        /// Optional orthogonal contribution for line breaking in the same postorder visit.
        float perpendicular = Float.NaN;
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
    /// Monotonic identifier isolating each top-level intrinsic probe from prior probes in the same pass.
    private long probeEpoch;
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

    /// Boundaries awaiting independent measurement.
    private final ArrayList<Widget> dirtyRoots = new ArrayList<>();
    /// Stable shallowest-first batch.
    private final ArrayList<Widget> flushScratch = new ArrayList<>();
    /// Requests a root measurement after recovery.
    private boolean fullLayoutRequired = true;
    /// Marks changed placements for scene projection.
    private final Consumer<Widget> onPaintDirty;
    /// Visits, cache misses and placements in the last frame.
    private int lastVisitedNodes, lastMeasuredNodes, lastPlacedNodes;

    /// Text-only reflow cannot alter subparts or viewport offsets.
    private boolean textOnly;

    /// True when only paragraphs were measured and their input rectangles stayed identical.
    public boolean unchangedTextGeometry() {
        return textOnly && lastMeasuredNodes > 0;
    }

    /// Total measurement and placement visits.
    public int lastVisitedNodes() { return lastVisitedNodes; }

    /// Final measurements that missed the cache.
    public int lastMeasuredNodes() { return lastMeasuredNodes; }

    /// Placement visits including pruned branches.
    public int lastPlacedNodes() { return lastPlacedNodes; }

    /// Starts a frame without carrying over counts from an earlier layout.
    public void resetPassMetrics() {
        lastVisitedNodes = lastMeasuredNodes = lastPlacedNodes = 0;
        textOnly = true;
        remaining = budget = fallbacks = 0;
        pass++;
    }

    /// Preserves the standalone solver entry point.
    public LayoutEngine(Measurement measurement, Consumer<Widget> continuation,
                        BiConsumer<ErrorBoundary, RuntimeException> recovery) {
        this(measurement, continuation, recovery, node -> {});
    }

    /// Connects layout to a host with scoped measurement and frame scheduling.
    public LayoutEngine(Measurement measurement, Consumer<Widget> continuation,
                        BiConsumer<ErrorBoundary, RuntimeException> recovery, Consumer<Widget> onPaintDirty) {
        this.onPaintDirty = onPaintDirty;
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
        return node.subtreePaintDirty();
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

    /// Discards cached measurements from an unpublished tree.
    public void invalidateAll() {
        fullLayoutRequired = true;
        dirtyRoots.clear();
        flushScratch.clear();
        for (var e : entries.values()) {
            e.dirty = true;
            e.queued = false;
            e.kind = null;
        }
    }

    /// Whether any boundary or external constraint needs attention.
    public boolean hasPendingLayout(Widget root, BoxConstraints constraints, float scaleFactor) {
        @Nullable Entry e = entries.get(root);
        return fullLayoutRequired || !dirtyRoots.isEmpty() || scale != scaleFactor || e == null
                || e.dirty || e.geometry == null || !constraints.equals(e.input)
                || !Objects.equals(root.fixedSize(), e.fixed);
    }

    /// Invalidates intrinsic contributions even across tight final constraints.
    public void markNeedsLayout(Widget node) {
        // Newly realized slots are measured by the active viewport.
        if (running || fullLayoutRequired) return;
        boolean layout = true;
        for (@Nullable Widget w = node; w != null; w = w.parent()) {
            var e = entry(w);
            // A second path may still need final layout beyond an intrinsic-only invalidation.
            if (e.invalidated == pass && (!layout || w != node && e.dirty && !e.queued && e.geometry != null)) break;
            e.invalidated = pass;
            e.kind = null;
            if (layout) {
                e.dirty = true;
                if (w.parent() == null || e.boundary && e.geometry != null
                        && Objects.equals(w.fixedSize(), e.fixed) && !(e.baseline && w.exportsDynamicBaseline())) {
                    enqueueRoot(w, e);
                    layout = false;
                }
            }
            layout |= e.intrinsicConsumer;
        }
    }

    /// Coalesces independent requests for one boundary.
    private void enqueueRoot(Widget node, Entry e) {
        if (!e.queued) {
            e.queued = true;
            dirtyRoots.add(node);
        }
    }

    /// Flushes shallow boundaries before independent descendants.
    public void layout(Widget root, BoxConstraints constraints, float scaleFactor) {
        if (running) throw new IllegalStateException("Recursive layout");
        PixelSnapper.checkScale(scaleFactor);
        resetPassMetrics();
        boolean scaleChanged = scaleFactor != scale;
        var first = entry(root);
        if (fullLayoutRequired || scaleChanged || first.dirty || first.geometry == null
                || !constraints.equals(first.input) || !Objects.equals(root.fixedSize(), first.fixed)) {
            first.dirty = true;
            enqueueRoot(root, first);
            fullLayoutRequired = false;
        }
        remaining = budget = maxIntrinsicSteps;
        scale = scaleFactor;
        while (!dirtyRoots.isEmpty()) {
            flushScratch.addAll(dirtyRoots);
            dirtyRoots.clear();
            flushScratch.sort(Comparator.comparingInt(Widget::depth));
            for (var node : flushScratch) {
                if (!node.isMounted()) continue;
                var e = entry(node);
                e.queued = false;
                if (e.requested == pass || !e.dirty) continue;
                boolean top = node == root;
                @Nullable Rect old = e.geometry == null ? null : e.geometry.logicalBounds();
                if (!top && old == null) {
                    markNeedsLayout(Objects.requireNonNull(node.parent()));
                    continue;
                }
                running = true;
                try {
                    measure(node, top ? constraints : e.input, !top && e.baseline, top);
                    placeTree(node, top ? 0 : Objects.requireNonNull(old).x(), top ? 0 : old.y(), scaleChanged);
                } catch (RuntimeException failure) {
                    @Nullable Widget ancestor = node.parent();
                    while (ancestor != null && !(ancestor instanceof ErrorBoundary)) ancestor = ancestor.parent();
                    if (!(ancestor instanceof ErrorBoundary boundary)) throw failure;
                    recoverSlot(boundary, failure);
                    continue;
                } finally {
                    running = false;
                }
                // A loose viewport can change its outer extent and displace siblings.
                if (!top && old != null && (old.width() != e.metrics.width() || old.height() != e.metrics.height())) {
                    markNeedsLayout(Objects.requireNonNull(node.parent()));
                }
            }
            flushScratch.clear();
            if (!dirtyRoots.isEmpty()) pass++;
        }
    }

    /// Restores an isolated boundary whose ancestors reused their measurements.
    private void recoverSlot(ErrorBoundary boundary, RuntimeException failure) {
        recovery.accept(boundary, failure);
        var bounds = Objects.requireNonNull(entry(boundary).geometry).logicalBounds();
        try {
            var child = boundary.children().getFirst();
            measure(child, BoxConstraints.tight(bounds.size()), false, false);
            placeTree(child, bounds.x(), bounds.y(), false);
            onPaintDirty.accept(boundary);
        } catch (RuntimeException rejected) {
            recovery.accept(boundary, rejected);
            throw rejected;
        }
    }

    /// Replaces only the failed branch inside an already allocated projection slot.
    public void layoutReplacement(Widget replacement, LayoutGeometry slot) {
        if (running) throw new IllegalStateException("Recursive recovery");
        running = true;
        try {
            var bounds = slot.logicalBounds();
            entry(replacement).dirty = true;
            measure(replacement, BoxConstraints.tight(bounds.size()), false, false);
            placeTree(replacement, bounds.x(), bounds.y(), false);
            onPaintDirty.accept(replacement);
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
        lastVisitedNodes++;
        if (e.requested == pass) throw new IllegalStateException("Duplicate final layout");
        e.requested = pass;
        if (!e.dirty && input.equals(e.input) && baseline == e.baseline && scale == e.scale
                && Objects.equals(node.fixedSize(), e.fixed)) return e.metrics;
        lastMeasuredNodes++;
        textOnly &= node.isTextOnlyLayoutLeaf();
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
            for (var activeChild : node.activeChildren()) measured(activeChild);
            e.dirty = false;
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
    private void placeTree(Widget node, float left, float top, boolean scaleChanged) {
        lastVisitedNodes++;
        lastPlacedNodes++;
        Entry e = entry(node);
        var metrics = e.metrics;
        @Nullable Rect previous = e.geometry == null ? null : e.geometry.logicalBounds();
        boolean resized = previous == null || metrics.width() != previous.width() || metrics.height() != previous.height();
        if (!scaleChanged && e.measured != pass && !resized && left == previous.x() && top == previous.y()) return;
        var bounds = new Rect(left, top, metrics.width(), metrics.height());
        var device = PixelSnapper.snap(bounds, scale);
        var geometry = new LayoutGeometry(bounds, PixelSnapper.toLogical(device, scale), device, metrics, e.boundary);
        if (e.geometry == null || !geometry.snappedLogicalBounds().equals(e.geometry.snappedLogicalBounds())) {
            textOnly = false;
        }
        if (!geometry.equals(e.geometry)) onPaintDirty.accept(node);
        e.geometry = geometry;
        if (node.isViewportClipBoundary()) {
            if (!scaleChanged && !resized && e.measured != pass) return;
            left = top = 0;
        }
        for (var child : node.activeChildren()) {
            Entry c = entry(child);
            placeTree(child, left + c.x, top + c.y, scaleChanged);
        }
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
        /// Also aggregate the other physical dimension.
        final boolean both;

        /// Starts at the root of a contribution.
        Probe(Widget node, IntrinsicKind kind, boolean both) {
            this.both = both;
            this.node = node;
            this.kind = kind;
        }
    }

    /// Converts a requested physical dimension to the child's writing axes.
    private static IntrinsicKind local(Widget parent, Widget child, IntrinsicKind kind) {
        IntrinsicKind remapped = parent.childIntrinsicKind(kind);
        boolean vertical = parent.environment().get(Environment.WRITING_MODE).isVertical();
        if (vertical == child.environment().get(Environment.WRITING_MODE).isVertical()) return remapped;
        return switch (remapped) {
            case MAX_INLINE -> IntrinsicKind.MAX_BLOCK;
            case MIN_INLINE -> IntrinsicKind.MIN_BLOCK;
            case MIN_BLOCK -> IntrinsicKind.MIN_INLINE;
            case MAX_BLOCK -> IntrinsicKind.MAX_INLINE;
        };
    }

    /// A depleted probe falls back to zero preferred extent and leaves final sizing to the parent.
    float probe(Widget child, IntrinsicKind kind, float cross) {
        return probe(child, kind, cross, false);
    }

    /// Returns the preferred physical dimensions for run stretching, subject to the same budget.
    Size preferred(Widget child) {
        int before = fallbacks;
        float inline = probe(child, IntrinsicKind.MAX_INLINE, Float.POSITIVE_INFINITY, true);
        if (fallbacks != before) return Size.ZERO;
        float block = entry(child).perpendicular;
        return child.environment().get(Environment.WRITING_MODE).isVertical()
                ? new Size(block, inline) : new Size(inline, block);
    }

    /// Computes optional companion dimensions in the same iterative traversal.
    private float probe(Widget child, IntrinsicKind kind, float cross, boolean both) {
        if (!(cross >= 0)) throw new IllegalArgumentException("Invalid intrinsic cross constraint");
        long epoch = ++probeEpoch;
        entry(child).intrinsicConsumer = true;
        var work = new ArrayDeque<Probe>();
        work.push(new Probe(child, Objects.requireNonNull(kind), both));
        while (!work.isEmpty()) {
            var step = work.peek();
            var e = entry(step.node);
            var children = step.node.children();
            if (step.index < 0) {
                if (e.kind == step.kind && e.cross == cross && (!step.both || !Float.isNaN(e.perpendicular))) {
                    work.pop();
                    continue;
                }
                if (remaining == 0 || e.probed == epoch || e.requested == pass) {
                    fallbacks++;
                    return 0;
                }
                remaining--;
                step.index = 0;
            }
            @Nullable Size fixed = step.node.fixedSize();
            if (fixed == null && !step.node.isViewportClipBoundary() && step.index < children.size()) {
                var next = children.get(step.index++);
                work.push(new Probe(next, local(step.node, next, step.kind),
                        step.both || Float.isFinite(cross) && step.node.needsIntrinsicLineBreaks(step.kind)));
                continue;
            }
            e.probed = epoch;
            probeContext = new IntrinsicContext(this, step.node, step.kind, cross);
            try {
                boolean inline = step.kind == IntrinsicKind.MIN_INLINE || step.kind == IntrinsicKind.MAX_INLINE;
                float value = fixed == null ? step.node.computeIntrinsic(probeContext, step.kind, cross)
                        : inline != probeContext.writingMode().isVertical() ? fixed.width() : fixed.height();
                if (!(value >= 0) || !Float.isFinite(value)) {
                    throw new IllegalStateException("Invalid intrinsic size " + value
                            + " for " + step.node.getClass().getSimpleName() + " (" + step.kind + ")");
                }
                e.perpendicular = Float.NaN;
                if (step.both) {
                    if (remaining == 0) {
                        fallbacks++;
                        return 0;
                    }
                    remaining--;
                    var other = inline ? IntrinsicKind.MAX_BLOCK : IntrinsicKind.MAX_INLINE;
                    probeContext = new IntrinsicContext(this, step.node, other, Float.POSITIVE_INFINITY);
                    float paired = fixed == null
                            ? step.node.computeIntrinsic(probeContext, other, Float.POSITIVE_INFINITY)
                            : inline != probeContext.writingMode().isVertical() ? fixed.height() : fixed.width();
                    if (!(paired >= 0) || !Float.isFinite(paired)) throw new IllegalStateException("Invalid intrinsic size");
                    e.perpendicular = paired;
                }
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
        var e = entry(child);
        var requested = local(owner, child, context.kind());
        return e.kind == requested ? e.natural : e.perpendicular;
    }

    /// Evaluates a direct child's intrinsic contribution under a resolved perpendicular {@code crossExtent}.
    float contribution(IntrinsicContext context, Widget owner, Widget child, float crossExtent) {
        if (context != probeContext || child.parent() != owner) {
            throw new IllegalStateException("Invalid intrinsic child");
        }
        var e = entry(child);
        var requested = local(owner, child, context.kind());
        if (e.kind == requested && e.cross == crossExtent) {
            return e.natural;
        }
        if (!(crossExtent >= 0) || remaining == 0 || e.requested == pass) {
            return e.kind == requested ? e.natural : e.perpendicular;
        }
        var saved = probeContext;
        try {
            return probe(child, requested, crossExtent, false);
        } finally {
            probeContext = saved;
        }
    }

    /// Reads a precomputed orthogonal contribution for line breaking.
    float lineExtent(IntrinsicContext context, Widget owner, Widget child) {
        if (context != probeContext || child.parent() != owner || Float.isNaN(entry(child).perpendicular))
            throw new IllegalStateException("Missing line extent");
        return entry(child).perpendicular;
    }
}
