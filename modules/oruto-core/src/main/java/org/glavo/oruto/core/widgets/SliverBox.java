package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.scroll.*;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.List;
import java.util.Objects;

/// A permanently mounted section with a tight cross axis and unbounded main axis.
/// A nested same-axis scrollable collapses to zero unless given a finite main-axis size,
/// for example with {@link Widget#fixedSize(float, float)}.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SliverBox extends Sliver {
    /// The same widget keeps its state and focus outside the cache window.
    private final Widget child;
    /// Last measured main-axis length.
    private float extent;

    /// Wraps an ordinary widget without introducing a second mount.
    private SliverBox(Widget child) { this.child = Objects.requireNonNull(child); }

    /// Creates a persistent section with an independent identity.
    public static SliverBox of(Widget child) { return new SliverBox(child); }

    /// Creates a persistent section addressable by the given key.
    public static SliverBox of(Object key, Widget child) { return of(child).key(key); }

    /// Assigns the section and item identity together.
    @Override public SliverBox key(Object value) {
        super.key(value);
        return this;
    }

    /// The last measured length is the next pass's estimate.
    @Override protected double estimatedExtent() { return extent; }

    /// Persistent slots do not consume the virtual row budget.
    @Override protected int collectSlots(SliverHost host, SliverConstraints constraints, int budget, List<Widget> sink) {
        sink.add(child);
        return budget;
    }

    /// Measures the persistent subtree or reuses its cached metrics.
    @Override protected void measureRealized(LayoutContext cx, BoxConstraints constraints, ScrollAxis axis) {
        var size = cx.layout(child, constraints, false);
        extent = axis == ScrollAxis.VERTICAL ? size.height() : size.width();
    }

    /// Bounds distant placements before narrowing to the layout engine's coordinates.
    @Override protected void placeRealized(LayoutContext cx, SliverConstraints constraints, SliverGeometry geometry,
                                           double start, double origin, ScrollAxis axis) {
        double relative = start - origin;
        if (!geometry.visible()) relative = Math.clamp(relative, -1_000_000d, 1_000_000d);
        if (axis == ScrollAxis.VERTICAL) cx.place(child, 0, (float) relative);
        else cx.place(child, (float) relative, 0);
    }

    /// The box itself is the only anchorable item.
    @Override protected SliverAnchor captureAnchor(double localOffset) {
        return new SliverAnchor(key(), key(), Math.clamp(localOffset, 0, extent));
    }

    /// Keeps the reading position inside a resized box.
    @Override protected double resolveAnchorOffset(Object itemKey, double intraItemOffsetDp) {
        return key().equals(itemKey) ? Math.clamp(intraItemOffsetDp, 0, extent) : Double.NaN;
    }
}
