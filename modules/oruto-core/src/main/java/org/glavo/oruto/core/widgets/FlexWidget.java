package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BaselineKind;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-line flex layout. Shrinkable items use intrinsic bases and grow-only items start at zero.
/// Unbounded main axes take the natural size of every child.
@NotNullByDefault
public sealed class FlexWidget extends ContainerWidget permits RowWidget, ColumnWidget {
    /// Physical or writing-relative axis.
    private FlexDirection direction;
    /// Main-axis free space policy.
    private MainAxisAlignment mainAxis = MainAxisAlignment.START;
    /// Default cross-axis positioning.
    private CrossAxisAlignment crossAxis = CrossAxisAlignment.START;
    /// Explicit spacing overrides the styled gap.
    private float gap = Float.NaN;

    /// Creates an empty flex container.
    public FlexWidget(FlexDirection direction) {
        this.direction = Objects.requireNonNull(direction);
    }

    /// Creates an empty flex container.
    public static FlexWidget create(FlexDirection direction) {
        return new FlexWidget(direction);
    }

    /// Changes the main axis while preserving each child's mount.
    public FlexWidget direction(FlexDirection value) {
        checkMutation();
        if (direction != Objects.requireNonNull(value)) {
            direction = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Sets the minimum space between neighbors.
    public FlexWidget gap(float value) {
        checkMutation();
        if (!(value >= 0) || !Float.isFinite(value)) throw new IllegalArgumentException("Invalid flex gap");
        gap = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Resolves spacing in logical units.
    private float gap() {
        return Float.isNaN(gap) ? presented(StyleKey.GAP) : gap;
    }

    /// Chooses how unused main-axis space is distributed.
    public FlexWidget mainAxisAlignment(MainAxisAlignment alignment) {
        checkMutation();
        mainAxis = Objects.requireNonNull(alignment);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Chooses the cross-axis policy for children without an override.
    public FlexWidget crossAxisAlignment(CrossAxisAlignment alignment) {
        checkMutation();
        crossAxis = Objects.requireNonNull(alignment);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Replaces direct children in document order.
    @Override
    public FlexWidget children(WidgetSource... sources) {
        super.children(sources);
        return this;
    }

    /// Installs local declarations.
    @Override
    public FlexWidget style(Consumer<StyleBuilder> configurer) {
        super.style(configurer);
        return this;
    }

    /// Installs a reusable sheet.
    @Override
    public FlexWidget style(StyleSheet sheet) {
        super.style(sheet);
        return this;
    }

    /// Whether the main axis runs along physical X.
    private boolean horizontal(WritingMode mode) {
        return switch (direction) {
            case ROW -> true;
            case COLUMN -> false;
            case INLINE -> !mode.isVertical();
            case BLOCK -> mode.isVertical();
        };
    }

    /// Only logical directions reverse their horizontal axis.
    private boolean reverseX(WritingMode mode) {
        return (direction == FlexDirection.INLINE || direction == FlexDirection.BLOCK)
                && (mode.isVertical() ? mode == WritingMode.VERTICAL_RL
                : environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL);
    }

    /// A child's explicit cross alignment wins over the container.
    private CrossAxisAlignment alignment(Widget child) {
        return Objects.requireNonNullElse(FlexItemWidget.get(child).alignSelf(), crossAxis);
    }

    /// Applies the final allocation once, forwarding the first baseline when required.
    private float measureChild(LayoutContext cx, Widget child, boolean row, float min, float max,
                               float minCross, float cross) {
        var align = alignment(child);
        float lower = align == CrossAxisAlignment.STRETCH ? (Float.isFinite(cross) ? cross : minCross) : 0;
        var limits = row ? new BoxConstraints(min, max, lower, cross) : new BoxConstraints(lower, cross, min, max);
        boolean baseline = align == CrossAxisAlignment.BASELINE && row != cx.writingMode().isVertical()
                || cx.parentUsesBaseline() && child == children().getFirst();
        var size = cx.layout(child, limits, baseline);
        return row ? size.width() : size.height();
    }

    /// Shrink in proportion to the weighted bases. When a child hits zero, solve the
    /// remaining monotone piecewise-linear budget without repeating any measurements.
    private double shrinkRatio(float[] bases, float[] shrinks, double excess, double weight, double maxFactor) {
        if (excess <= 0 || weight == 0) return 0;
        double ratio = excess / weight;
        if (ratio * maxFactor <= 1) return ratio;
        double upper = 0;
        for (float factor : shrinks) {
            if (factor > 0) upper = Math.max(upper, 1.0 / factor);
        }
        long low = Double.doubleToLongBits(ratio);
        long high = Double.doubleToLongBits(upper);
        // Positive doubles sort by bit pattern, bounding the search even for extreme factors.
        while (low + 1 < high) {
            long mid = low + (high - low) / 2;
            double scale = Double.longBitsToDouble(mid);
            double reclaimed = 0;
            for (int i = 0; i < bases.length; i++) {
                reclaimed += bases[i] * Math.min(1, shrinks[i] * scale);
            }
            if (reclaimed < excess) low = mid;
            else high = mid;
        }
        return Double.longBitsToDouble(high);
    }

    /// Non-flexible children are measured before probing and sizing flexible siblings.
    private void allocate(LayoutContext cx, boolean row, float main, float minCross, float cross) {
        double free = main - (double) gap() * Math.max(0, children().size() - 1);
        int flexCount = 0;
        // Pass 1: measure non-flexible items so wide shrinkable siblings cannot crush them to zero.
        for (int i = 0; i < children().size(); i++) {
            var child = children().get(i);
            var item = FlexItemWidget.get(child);
            if (!Float.isFinite(main) || (item.flexGrow() == 0 && item.flexShrink() == 0)) {
                float childMax = Float.isFinite(main) ? Math.max(0f, (float) free) : main;
                free -= measureChild(cx, child, row, 0, childMax, minCross, cross);
            } else {
                flexCount++;
            }
        }
        if (flexCount == 0) return;
        // Pass 2: probe flexible bases, then distribute remaining space or reclaim overflow.
        float[] bases = new float[children().size()];
        float[] shrinks = new float[children().size()];
        double grow = 0, shrink = 0, maxFactor = 0;
        for (int i = 0; i < children().size(); i++) {
            var child = children().get(i);
            var item = FlexItemWidget.get(child);
            if (item.flexGrow() == 0 && item.flexShrink() == 0) continue;
            float factor = item.flexShrink();
            shrinks[i] = factor;
            if (factor > 0) {
                var mode = child.environment().get(Environment.WRITING_MODE);
                var kind = row != mode.isVertical() ? IntrinsicKind.MAX_INLINE : IntrinsicKind.MAX_BLOCK;
                bases[i] = cx.intrinsic(child, kind, cross);
                // On budget exhaustion use the finite extrinsic extent, then shrink as usual.
                if (cx.lastIntrinsicFallback()) bases[i] = main;
                free -= bases[i];
                shrink += (double) factor * bases[i];
                maxFactor = Math.max(maxFactor, factor);
            }
            grow += item.flexGrow();
        }
        double expansion = grow == 0 ? 0 : Math.max(0, free) / grow;
        double reduction = shrinkRatio(bases, shrinks, -free, shrink, maxFactor);
        for (int i = 0; i < children().size(); i++) {
            var child = children().get(i);
            var item = FlexItemWidget.get(child);
            if (item.flexGrow() == 0 && item.flexShrink() == 0) continue;
            float size = (float) (bases[i] * Math.max(0, 1 - item.flexShrink() * reduction)
                    + item.flexGrow() * expansion);
            measureChild(cx, child, row, size, size, minCross, cross);
        }
    }

    /// Aligns a baseline-less child by its trailing edge.
    private static float baseline(LayoutMetrics metrics, BaselineKind kind, float cross) {
        return metrics.hasBaseline(kind) ? metrics.baseline(kind) : cross;
    }

    /// Measures each child once and reserves room on both sides of the shared baseline.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        boolean row = horizontal(cx.writingMode());
        float mainLimit = row ? constraints.maxWidth() : constraints.maxHeight();
        float minCross = row ? constraints.minHeight() : constraints.minWidth();
        float crossLimit = row ? constraints.maxHeight() : constraints.maxWidth();
        boolean useBaselineAxis = row != cx.writingMode().isVertical();
        allocate(cx, row, mainLimit, minCross, crossLimit);
        var kind = BaselineKind.defaultFor(cx.writingMode());
        float total = gap() * Math.max(0, children().size() - 1);
        float cross = 0, above = 0, below = 0;
        for (var child : children()) {
            var metrics = cx.metrics(child);
            total += row ? metrics.width() : metrics.height();
            float extent = row ? metrics.height() : metrics.width();
            cross = Math.max(cross, extent);
            if (useBaselineAxis && alignment(child) == CrossAxisAlignment.BASELINE) {
                float base = baseline(metrics, kind, extent);
                above = Math.max(above, base);
                below = Math.max(below, extent - base);
            }
        }
        cross = Math.max(cross, above + below);
        var size = constraints.constrain(row ? new Size(total, cross) : new Size(cross, total));
        return position(cx, row, size, total, kind, above, useBaselineAxis);
    }

    /// Distributes excess space and records physical offsets relative to this container.
    private LayoutMetrics position(LayoutContext cx, boolean row, Size size, float total, BaselineKind kind,
                                   float above, boolean useBaselineAxis) {
        int count = children().size();
        if (count == 0) return LayoutMetrics.of(size.width(), size.height());
        float main = row ? size.width() : size.height();
        float cross = row ? size.height() : size.width();
        float free = Math.max(0, main - total);
        float extra = switch (mainAxis) {
            case SPACE_AROUND -> free / count;
            case SPACE_BETWEEN -> count > 1 ? free / (count - 1) : 0;
            case SPACE_EVENLY -> free / (count + 1);
            default -> 0;
        };
        float cursor = switch (mainAxis) {
            case CENTER -> free / 2;
            case END -> free;
            case SPACE_AROUND -> extra / 2;
            case SPACE_EVENLY -> extra;
            default -> 0;
        };
        boolean reverse = reverseX(cx.writingMode());
        float alphabetic = Float.NaN;
        float central = Float.NaN;
        for (var child : children()) {
            var metrics = cx.metrics(child);
            float length = row ? metrics.width() : metrics.height();
            float extent = row ? metrics.height() : metrics.width();
            var align = alignment(child);
            float offset = switch (align) {
                case START, STRETCH -> 0;
                case END -> cross - extent;
                case CENTER -> (cross - extent) / 2;
                case BASELINE -> useBaselineAxis ? above - baseline(metrics, kind, extent) : 0;
            };
            float x = row ? cursor : offset;
            float y = row ? offset : cursor;
            if (reverse && (row || align != CrossAxisAlignment.BASELINE)) x = size.width() - x - metrics.width();
            cx.place(child, x, y);
            if (child == children().getFirst()) {
                alphabetic = y + metrics.alphabeticBaseline();
                central = x + metrics.centralBaseline();
            }
            cursor += length + gap() + extra;
        }
        return new LayoutMetrics(size.width(), size.height(), alphabetic, central);
    }

    /// Adds neighboring bases on the main axis and takes the maximum on the cross axis.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        boolean alongMain = (inline != cx.writingMode().isVertical()) == horizontal(cx.writingMode());
        float result = alongMain ? gap() * Math.max(0, children().size() - 1) : 0;
        for (var child : children()) {
            float value = cx.intrinsic(child);
            result = alongMain ? result + value : Math.max(result, value);
        }
        return result;
    }

    /// The first baseline follows the first child's size and alignment.
    @Override
    public boolean exportsDynamicBaseline() {
        return !children().isEmpty();
    }
}
