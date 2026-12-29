package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.text.TextDirection;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;

/// Single-pass responsive layout containers shared across the redesigned gallery shell and rooms.
@NotNullByDefault
final class GalleryLayout {
    /// Utility container only.
    private GalleryLayout() {}

    /// Switches between compact and wide shell trees based strictly on physical viewport width.
    /// Checking physical width keeps desktop vertical writing modes (for example 1240x820) in wide-rail mode.
    @NotNullByDefault
    static final class ResponsiveViewport extends ContainerWidget {
        /// Physical width breakpoint in logical pixels separating compact drawer mode from wide rail mode.
        private final float breakpoint;
        /// Reactive compact flag driving the subtree switch.
        private final Signal<Boolean> compact = Signal.of(false);
        /// Built child switching cleanly between compact and wide shells.
        private final Widget child;
        /// Pending transition scheduled after commit to avoid re-entrant updates during measure.
        private boolean scheduled;
        /// Target compact value of the pending transition.
        private boolean pendingCompact;

        /// Creates a responsive viewport that collapses below {@code breakpoint} physical pixels.
        ResponsiveViewport(float breakpoint, Function<Boolean, Widget> builder) {
            this.breakpoint = breakpoint;
            this.child = Switch.of(compact, builder);
            children(child);
        }

        /// Measures the active branch once and schedules a post-commit switch when the breakpoint flips.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean finite = Float.isFinite(limits.maxWidth());
            boolean nextCompact = finite && limits.maxWidth() < breakpoint;
            if (nextCompact != compact.peek() && (!scheduled || pendingCompact != nextCompact)) {
                pendingCompact = nextCompact;
                scheduled = true;
                runtime().scheduleAfterCommit(() -> {
                    scheduled = false;
                    if (isMounted() && pendingCompact != compact.peek()) {
                        compact.set(pendingCompact);
                    }
                });
            }
            var measured = cx.layout(child, limits, false);
            cx.place(child, 0f, 0f);
            var size = limits.constrain(new Size(measured.width(), measured.height()));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Padded, max-width-centered horizontal stage that preserves natural block flow in vertical writing modes.
    @NotNullByDefault
    static final class ContentStage extends ContainerWidget {
        /// Maximum content width in horizontal writing modes.
        private final float maxWidth;
        /// Whether compact padding should be applied.
        private final boolean compact;
        /// Content widget rendered inside the stage.
        private final Widget child;

        /// Creates a centered content stage with compact-aware outer padding.
        ContentStage(float maxWidth, boolean compact, Widget child) {
            this.maxWidth = maxWidth;
            this.compact = compact;
            this.child = child;
            children(child);
        }

        /// Measures the single child once inside padded bounds and returns constrained dimensions.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean vertical = cx.writingMode().isVertical();
            float padInline = compact ? 16f : 28f;
            float padBlock = compact ? 14f : 22f;
            if (vertical) {
                float innerH = Float.isFinite(limits.maxHeight())
                        ? Math.max(0f, limits.maxHeight() - padInline * 2f)
                        : Float.POSITIVE_INFINITY;
                float innerW = Float.isFinite(limits.maxWidth())
                        ? Math.max(0f, limits.maxWidth() - padBlock * 2f)
                        : Float.POSITIVE_INFINITY;
                var childLimits = new BoxConstraints(0f, innerW, Float.isFinite(innerH) ? innerH : 0f, innerH);
                var measured = cx.layout(child, childLimits, false);
                cx.place(child, padBlock, padInline);
                var size = limits.constrain(new Size(measured.width() + padBlock * 2f, measured.height() + padInline * 2f));
                return LayoutMetrics.of(size.width(), size.height());
            }
            float availW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : maxWidth + padInline * 2f;
            float contentMax = Math.max(0f, Math.min(maxWidth, availW - padInline * 2f));
            var childLimits = new BoxConstraints(contentMax, contentMax, 0f, Float.POSITIVE_INFINITY);
            var measured = cx.layout(child, childLimits, false);
            float offsetX = Math.max(padInline, (availW - measured.width()) / 2f);
            cx.place(child, offsetX, padBlock);
            var size = limits.constrain(new Size(availW, measured.height() + padBlock * 2f));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Single-pass O(N) auto-fitting card grid that adapts column count to available width.
    @NotNullByDefault
    static final class ResponsiveGrid extends ContainerWidget {
        /// Minimum column width before wrapping items onto the next row.
        private final float minItemWidth;
        /// Horizontal and vertical spacing between tiles.
        private final float gap;
        /// Immutable list of grid items measured at most once per layout pass.
        private final List<Widget> items;

        /// Creates a responsive grid with the given minimum card width and gutter.
        ResponsiveGrid(float minItemWidth, float gap, List<Widget> items) {
            this.minItemWidth = minItemWidth;
            this.gap = gap;
            this.items = List.copyOf(items);
            children(this.items.toArray(Widget[]::new));
        }

        /// Lays out every item exactly once across computed columns (or along the block axis when vertical).
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            int count = items.size();
            if (count == 0) return LayoutMetrics.of(0f, 0f);
            boolean vertical = cx.writingMode().isVertical();
            if (vertical) {
                float availH = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 640f;
                float cursorX = 0f;
                float maxH = 0f;
                for (int i = 0; i < count; i++) {
                    var item = items.get(i);
                    var m = cx.layout(item, new BoxConstraints(0f, Float.POSITIVE_INFINITY, 0f, availH), false);
                    cx.place(item, cursorX, 0f);
                    cursorX += m.width() + (i + 1 < count ? gap : 0f);
                    maxH = Math.max(maxH, m.height());
                }
                var size = limits.constrain(new Size(cursorX, maxH));
                return LayoutMetrics.of(size.width(), size.height());
            }
            float availW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : minItemWidth * 2f + gap;
            int cols = Math.max(1, Math.min(count, (int) Math.floor((availW + gap) / (minItemWidth + gap))));
            float colW = Math.max(0f, (availW - gap * (cols - 1)) / cols);
            var cellLimits = new BoxConstraints(colW, colW, 0f, Float.POSITIVE_INFINITY);
            float[] heights = new float[count];
            for (int i = 0; i < count; i++) {
                heights[i] = cx.layout(items.get(i), cellLimits, false).height();
            }
            boolean rtl = environment().get(org.glavo.oruto.core.environment.Environment.TEXT_DIRECTION)
                    == org.glavo.oruto.text.TextDirection.RTL;
            float y = 0f;
            for (int rowStart = 0; rowStart < count; rowStart += cols) {
                int rowEnd = Math.min(count, rowStart + cols);
                float rowH = 0f;
                for (int i = rowStart; i < rowEnd; i++) {
                    rowH = Math.max(rowH, heights[i]);
                }
                for (int i = rowStart; i < rowEnd; i++) {
                    int col = i - rowStart;
                    float x = rtl ? availW - (col + 1) * colW - col * gap : col * (colW + gap);
                    cx.place(items.get(i), x, y);
                }
                y += rowH + (rowEnd < count ? gap : 0f);
            }
            var size = limits.constrain(new Size(availW, y));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Keeps two groups at their preferred widths, wrapping the second when they cannot share a row.
    @NotNullByDefault
    static final class WrappingPair extends ContainerWidget {
        /// Minimum separation on either axis.
        private final float gap;

        /// Places the groups at opposite ends of a shared row or at the start of consecutive rows.
        WrappingPair(float gap, Widget first, Widget second) {
            this.gap = gap;
            children(first, second);
        }

        /// Measures each group against the whole row so neither receives only the leftover space.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var first = children().getFirst();
            var second = children().getLast();
            var loose = limits.loosen();
            var a = cx.layout(first, loose);
            var b = cx.layout(second, loose);
            float rowWidth = a.width() + gap + b.width();
            boolean wrap = rowWidth > limits.maxWidth();
            var size = limits.constrain(wrap
                    ? new Size(Math.max(a.width(), b.width()), a.height() + gap + b.height())
                    : new Size(rowWidth, Math.max(a.height(), b.height())));
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            cx.place(first, rtl ? size.width() - a.width() : 0f,
                    wrap ? 0f : (size.height() - a.height()) / 2f);
            // The second group moves from the trailing edge to the leading edge when wrapped.
            cx.place(second, rtl == wrap ? size.width() - b.width() : 0f,
                    wrap ? a.height() + gap : (size.height() - b.height()) / 2f);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Single-pass O(N) two-pane container placing children side by side when wide or stacked when compact.
    @NotNullByDefault
    static final class ResponsivePair extends ContainerWidget {
        /// Minimum horizontal width required for side-by-side placement.
        private final float breakpoint;
        /// Spacing between the two children.
        private final float gap;
        /// Relative weight assigned to the first child when placed side by side.
        private final float firstWeight;
        /// Relative weight assigned to the second child when placed side by side.
        private final float secondWeight;
        /// First child widget.
        private final Widget first;
        /// Second child widget.
        private final Widget second;

        /// Creates a responsive pair splitting horizontally at or above {@code breakpoint}.
        ResponsivePair(float breakpoint, float gap, float firstWeight, float secondWeight,
                       Widget first, Widget second) {
            this.breakpoint = breakpoint;
            this.gap = gap;
            this.firstWeight = firstWeight;
            this.secondWeight = secondWeight;
            this.first = first;
            this.second = second;
            children(first, second);
        }

        /// Lays out each child once, side by side on wide horizontal viewports and stacked otherwise.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean vertical = cx.writingMode().isVertical();
            float availW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : breakpoint;
            boolean sideBySide = !vertical && availW >= breakpoint;
            if (sideBySide) {
                float usable = Math.max(0f, availW - gap);
                float totalWeight = Math.max(0.001f, firstWeight + secondWeight);
                float w1 = usable * (firstWeight / totalWeight);
                float w2 = Math.max(0f, usable - w1);
                var m1 = cx.layout(first, new BoxConstraints(w1, w1, 0f, Float.POSITIVE_INFINITY), false);
                var m2 = cx.layout(second, new BoxConstraints(w2, w2, 0f, Float.POSITIVE_INFINITY), false);
                boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                cx.place(first, rtl ? availW - w1 : 0f, 0f);
                cx.place(second, rtl ? 0f : w1 + gap, 0f);
                var size = limits.constrain(new Size(availW, Math.max(m1.height(), m2.height())));
                return LayoutMetrics.of(size.width(), size.height());
            }
            if (vertical) {
                float availH = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 640f;
                var m1 = cx.layout(first, new BoxConstraints(0f, Float.POSITIVE_INFINITY, 0f, availH), false);
                var m2 = cx.layout(second, new BoxConstraints(0f, Float.POSITIVE_INFINITY, 0f, availH), false);
                cx.place(first, 0f, 0f);
                cx.place(second, m1.width() + gap, 0f);
                var size = limits.constrain(new Size(m1.width() + gap + m2.width(), Math.max(m1.height(), m2.height())));
                return LayoutMetrics.of(size.width(), size.height());
            }
            var stacked = new BoxConstraints(availW, availW, 0f, Float.POSITIVE_INFINITY);
            var m1 = cx.layout(first, stacked, false);
            var m2 = cx.layout(second, stacked, false);
            cx.place(first, 0f, 0f);
            cx.place(second, 0f, m1.height() + gap);
            var size = limits.constrain(new Size(availW, m1.height() + gap + m2.height()));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
