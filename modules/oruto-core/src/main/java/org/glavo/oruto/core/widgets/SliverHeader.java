package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.scroll.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/// A persistent header that collapses to its minimum length and optionally pins there.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SliverHeader extends Sliver {
    /// Clips the tightly sized child and intercepts hits on uncovered header space.
    @NotNullByDefault
    private static final class HeaderHost extends ContainerWidget {
        /// The child remains in document order for focus and semantics.
        HeaderHost() { hitTestPolicy(HitTestPolicy.OPAQUE); }

        /// Clips descendants in local coordinates without applying another scroll offset.
        @Override public boolean isViewportClipBoundary() { return true; }
    }

    /// Single persistent slot.
    private final HeaderHost slot = new HeaderHost();
    /// Fully collapsed main-axis size.
    private float min;
    /// Expanded size and document length.
    private float max;
    /// Whether the expanded size was set explicitly.
    private boolean hasMax;
    /// Whether the header stays at the leading paint edge.
    private boolean pinned = true;
    /// Whether this slot currently paints above the scrolling document.
    private boolean elevated;
    /// Size chosen before the single measurement pass.
    private float measured;
    /// Fraction of available collapse consumed by scrolling.
    private float progress;
    /// Lazily observed, committed collapse fraction.
    private @Nullable FloatSignal signal;

    /// Starts with an empty slot and zero extents.
    private SliverHeader() {}

    /// Creates a fixed-size sticky header.
    public static SliverHeader pinned(Widget child, float extent) {
        return create().minExtent(extent).maxExtent(extent).child(child);
    }

    /// Creates a configurable header. Supply a child before mounting.
    public static SliverHeader create() { return new SliverHeader(); }

    /// Assigns a stable section identity.
    @Override public SliverHeader key(Object value) {
        super.key(value);
        return this;
    }

    /// Sets the content of the opaque header slot.
    public SliverHeader child(Widget child) {
        slot.children(Objects.requireNonNull(child));
        return this;
    }

    /// Sets the collapsed length. An unspecified maximum follows the minimum.
    public SliverHeader minExtent(float value) {
        if (!Float.isFinite(value) || value < 0 || hasMax && value > max) {
            throw new IllegalArgumentException("Invalid minimum header extent");
        }
        markNeedsLayout();
        min = value;
        if (!hasMax) max = value;
        return this;
    }

    /// Sets the expanded length, which must be at least the collapsed length.
    public SliverHeader maxExtent(float value) {
        if (!Float.isFinite(value) || value < min) throw new IllegalArgumentException("Invalid maximum header extent");
        markNeedsLayout();
        max = value;
        hasMax = true;
        return this;
    }

    /// Enables pinning after collapse, or lets the collapsed header scroll away.
    public SliverHeader pinned(boolean value) {
        markNeedsLayout();
        pinned = value;
        return this;
    }

    /// Whether the header remains visible after collapse.
    public boolean isPinned() { return pinned; }

    /// Fully expanded main-axis size.
    public float maxExtent() { return max; }

    /// Fully collapsed main-axis size.
    public float minExtent() { return min; }

    /// Current collapse fraction, zero for a fixed-size header.
    public float shrinkProgress() { return progress; }

    /// Observes the final fraction after each successful commit.
    public ReadableFloatSignal shrinkProgressSignal() {
        if (signal == null) signal = Signal.ofFloat(progress);
        return signal;
    }

    /// Requires a configured child before first realization.
    @Override protected void onMount(SliverHost host) {
        if (slot.children().isEmpty()) throw new IllegalStateException("Missing header child");
    }

    /// Expanded length remains in the document throughout collapse.
    @Override protected double estimatedExtent() { return max; }

    /// Includes the part of this header covered by preceding pinned content.
    private double extent(SliverConstraints constraints) {
        return Math.clamp(max - (constraints.scrollOffset() + constraints.overlap()), min, max);
    }

    /// Reserves the persistent slot independently of the virtual cell budget.
    @Override protected int collectSlots(SliverHost host, SliverConstraints constraints, int budget, List<Widget> sink) {
        measured = (float) extent(constraints);
        sink.add(slot);
        return budget;
    }

    /// Tight constraints propagate through the clipping host to the header content.
    @Override protected void measureRealized(LayoutContext cx, BoxConstraints constraints, ScrollAxis axis) {
        cx.layout(slot, axis == ScrollAxis.VERTICAL ? BoxConstraints.tightFor(constraints.maxWidth(), measured)
                : BoxConstraints.tightFor(measured, constraints.maxHeight()), false);
    }

    /// Pinning preserves paint even after the header consumes no more layout space.
    @Override protected SliverGeometry estimateGeometry(SliverConstraints constraints) {
        if (!pinned) return super.estimateGeometry(constraints);
        double current = extent(constraints);
        double overlap = constraints.overlap();
        double paint = Math.min(current, Math.max(0, constraints.remainingPaintExtent() - overlap));
        double layout = Math.clamp(max - constraints.scrollOffset(), 0, constraints.remainingPaintExtent());
        return new SliverGeometry(max, paint, layout, overlap, max, 0, paint > 0, paint < current);
    }

    /// Placement in an unbounded document has no section push-off.
    @Override protected void placeRealized(LayoutContext cx, SliverConstraints constraints, SliverGeometry geometry,
                                           double start, double origin, ScrollAxis axis) {
        placeWithin(cx, constraints, geometry, start, origin, axis, Double.POSITIVE_INFINITY);
    }

    /// Clamps a grouped header to the section end before converting to floating-origin coordinates.
    void placeWithin(LayoutContext cx, SliverConstraints constraints, SliverGeometry geometry,
                     double start, double origin, ScrollAxis axis, double sectionEnd) {
        double current = extent(constraints);
        // The local offset equals max(0, viewportOffset - start), even before reaching this section.
        double pin = start + constraints.scrollOffset() + constraints.overlap();
        double position = pinned ? Math.min(pin, sectionEnd - current)
                : start + Math.min(constraints.scrollOffset(), max - current);
        elevated = pinned && geometry.visible() && sectionEnd > pin;
        double relative = position - origin;
        if (!geometry.visible() || sectionEnd <= pin) relative = Math.clamp(relative, -1_000_000, 1_000_000);
        if (axis == ScrollAxis.VERTICAL) cx.place(slot, 0, (float) relative);
        else cx.place(slot, (float) relative, 0);
        progress = max == min ? 0 : (float) ((max - current) / ((double) max - min));
        // Only final placement publishes, coalescing all preceding geometry corrections.
        if (signal != null && signal.peek() != progress) {
            var id = slot.mountId();
            slot.runtime().scheduleAfterCommit(() -> {
                if (slot.isMounted() && slot.mountId().equals(id) && signal != null) signal.set(progress);
            });
        }
    }

    /// A changed preceding extent may require another measurement on the next commit.
    @Override protected boolean needsContinuation(SliverConstraints constraints) {
        return Math.abs(measured - extent(constraints)) > 0.5;
    }

    /// Only a visible pinned header rises above the scrolling content.
    @Override protected int paintPriority(Widget widget) { return elevated && widget == slot ? 1 : 0; }

    /// The header has a single document identity.
    @Override protected SliverAnchor captureAnchor(double localOffset) {
        return new SliverAnchor(key(), key(), Math.clamp(localOffset, 0, max));
    }

    /// Restores a position inside the expanded header.
    @Override protected double resolveAnchorOffset(Object itemKey, double intra) {
        return key().equals(itemKey) ? Math.clamp(intra, 0, max) : Double.NaN;
    }
}
