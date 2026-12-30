package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Two retained panes with a physical width breakpoint and logical flow.
@NotNullByDefault
public final class AdaptivePairWidget extends ContainerWidget {
    /// Physical threshold for horizontal side-by-side layout.
    private final float breakpoint;
    /// Horizontal and optional stacked gaps.
    private float gap, stackedGap = Float.NaN;
    /// First pane fraction when no width is pinned.
    private float fraction = .5f;
    /// Pinned pane width or NaN for proportional allocation.
    private float fixed = Float.NaN;
    /// Which pane receives the pinned width.
    private boolean pinFirst;
    /// Equalize heights or reverse stacked order.
    private boolean stretch, reverse;

    /// Retains the original child order for focus and state.
    private AdaptivePairWidget(float breakpoint, Widget first, Widget second) {
        this.breakpoint = AdaptiveLayout.extent(breakpoint);
        children(first, second);
    }

    /// Creates two equally weighted panes.
    public static AdaptivePairWidget of(float breakpoint, Widget first, Widget second) {
        return new AdaptivePairWidget(breakpoint, first, second);
    }

    /// Sets the default pane gap.
    public AdaptivePairWidget gap(float value) {
        checkMutation();
        gap = AdaptiveLayout.extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Overrides the gap for stacked panes.
    public AdaptivePairWidget stackedGap(float value) {
        checkMutation();
        stackedGap = AdaptiveLayout.extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Distributes remaining width proportionally, removing any pinned width.
    public AdaptivePairWidget weights(float firstWeight, float secondWeight) {
        checkMutation();
        AdaptiveLayout.positive(firstWeight);
        AdaptiveLayout.positive(secondWeight);
        float ratio = (float) (firstWeight / ((double) firstWeight + secondWeight));
        if (ratio == 0 || ratio == 1) throw new IllegalArgumentException("Unrepresentable weight ratio");
        fraction = ratio;
        fixed = Float.NaN;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Pins the first pane in side-by-side layout.
    public AdaptivePairWidget fixedFirstWidth(float width) {
        checkMutation();
        fixed = AdaptiveLayout.extent(width);
        pinFirst = true;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Pins the second pane in side-by-side layout.
    public AdaptivePairWidget fixedSecondWidth(float width) {
        checkMutation();
        fixed = AdaptiveLayout.extent(width);
        pinFirst = false;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Matches side-by-side heights using available or intrinsic block space.
    public AdaptivePairWidget stretchCrossAxis(boolean enabled) {
        checkMutation();
        stretch = enabled;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Places the second pane first only in stacked layout.
    public AdaptivePairWidget reverseWhenStacked(boolean enabled) {
        checkMutation();
        reverse = enabled;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Stacked gap inherits the horizontal gap unless explicitly set.
    private float separation() { return Float.isNaN(stackedGap) ? gap : stackedGap; }

    /// Measures each retained child under its final width allocation.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var first = children().getFirst();
        var second = children().getLast();
        var mode = cx.writingMode();
        boolean vertical = mode.isVertical(), rtl = AdaptiveLayout.reverseX(this, mode);
        float available = limits.maxWidth();
        if (!vertical && available >= breakpoint) {
            if (!Float.isFinite(available)) {
                float a = cx.intrinsic(first, IntrinsicKind.MAX_INLINE, limits.maxHeight());
                float b = cx.intrinsic(second, IntrinsicKind.MAX_INLINE, limits.maxHeight());
                available = Math.max(Math.max(breakpoint, limits.minWidth()), preferred(a, b));
            }
            float space = Math.max(0, available - gap);
            float a = Float.isNaN(fixed) ? space * fraction : pinFirst ? Math.min(fixed, space) : Math.max(0, space - fixed);
            float b = space - a;
            float min = 0;
            if (stretch) {
                min = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : Math.max(limits.minHeight(),
                        Math.max(cx.intrinsic(first, IntrinsicKind.MAX_BLOCK, a),
                                cx.intrinsic(second, IntrinsicKind.MAX_BLOCK, b)));
            }
            var left = cx.layout(first, new BoxConstraints(a, a, min, limits.maxHeight()));
            var right = cx.layout(second, new BoxConstraints(b, b, min, limits.maxHeight()));
            var size = limits.constrain(new Size(available, Math.max(left.height(), right.height())));
            AdaptiveLayout.place(cx, first, size, false, rtl, 0, 0);
            AdaptiveLayout.place(cx, second, size, false, rtl, available - b, 0);
            return LayoutMetrics.of(size.width(), size.height());
        }
        float inline = limits.maxInline(mode);
        var cell = BoxConstraints.fromLogical(mode, !vertical && Float.isFinite(inline) ? inline : 0,
                inline, 0, Float.POSITIVE_INFINITY);
        var start = reverse ? second : first;
        var end = reverse ? first : second;
        var a = cx.layout(start, cell);
        var b = cx.layout(end, cell);
        float offset = a.blockSize(mode) + separation();
        var size = AdaptiveLayout.constrain(limits, vertical, Math.max(a.inlineSize(mode), b.inlineSize(mode)),
                offset + b.blockSize(mode));
        AdaptiveLayout.place(cx, start, size, vertical, rtl, 0, 0);
        AdaptiveLayout.place(cx, end, size, vertical, rtl, 0, offset);
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Width that accommodates both panes at their requested proportions.
    private float preferred(float a, float b) {
        if (!Float.isNaN(fixed)) return fixed + gap + (pinFirst ? b : a);
        return gap + Math.max(a / fraction, b / (1 - fraction));
    }

    /// A stacked pair shares the inline axis and sums block contributions.
    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float cross) {
        float a = cx.intrinsic(children().getFirst()), b = cx.intrinsic(children().getLast());
        boolean vertical = cx.writingMode().isVertical();
        if (AdaptiveLayout.inline(kind)) {
            return vertical || kind == IntrinsicKind.MIN_INLINE ? Math.max(a, b) : preferred(a, b);
        }
        return vertical || cross < breakpoint ? a + separation() + b : Math.max(a, b);
    }
}
