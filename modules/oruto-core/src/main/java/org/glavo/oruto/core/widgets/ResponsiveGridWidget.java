package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.*;
import org.jetbrains.annotations.NotNullByDefault;
import java.util.List;

/// Auto-fitting equal inline tracks with logical block progression.
@NotNullByDefault
public final class ResponsiveGridWidget extends ContainerWidget {
    /// Preferred minimum track extent.
    private final float minimum;
    /// Track and run gaps.
    private float columnGap, rowGap;
    /// Inclusive column range, capped by the item count.
    private int minColumns = 1, maxColumns = Integer.MAX_VALUE;
    /// Whether to equalize cells within a row.
    private boolean uniform = true;

    /// Retains each cell across track count changes.
    private ResponsiveGridWidget(float minItemWidth, Widget[] items) {
        minimum = AdaptiveLayout.positive(minItemWidth);
        children(items);
    }

    /// Creates a grid in source order.
    public static ResponsiveGridWidget of(float minItemWidth, Widget... items) {
        return new ResponsiveGridWidget(minItemWidth, items);
    }

    /// Takes a snapshot of the item order.
    public static ResponsiveGridWidget of(float minItemWidth, List<? extends Widget> items) {
        return of(minItemWidth, items.toArray(Widget[]::new));
    }

    /// Sets the column gap.
    public ResponsiveGridWidget columnGap(float value) {
        checkMutation();
        columnGap = AdaptiveLayout.extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the row gap.
    public ResponsiveGridWidget rowGap(float value) {
        checkMutation();
        rowGap = AdaptiveLayout.extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets both gaps.
    public ResponsiveGridWidget gap(float value) {
        checkMutation();
        columnGap = rowGap = AdaptiveLayout.extent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the minimum number of columns.
    public ResponsiveGridWidget minColumns(int count) {
        checkMutation();
        if (count < 1 || count > maxColumns) throw new IllegalArgumentException("Invalid column range");
        minColumns = count;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the maximum number of columns.
    public ResponsiveGridWidget maxColumns(int count) {
        checkMutation();
        if (count < 1 || count < minColumns) throw new IllegalArgumentException("Invalid column range");
        maxColumns = count;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Stretches cells to their row height when intrinsic sizes are available.
    public ResponsiveGridWidget uniformRowHeight(boolean enabled) {
        checkMutation();
        uniform = enabled;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Fits tracks without creating empty columns.
    private int columns(float available) {
        int fit = (int) Math.floor((available + columnGap) / (minimum + columnGap));
        return Math.min(children().size(), Math.clamp(fit, minColumns, maxColumns));
    }

    /// Measures each cell exactly once after optional per-row intrinsic aggregation.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var items = children();
        if (items.isEmpty()) return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        var mode = cx.writingMode();
        boolean vertical = mode.isVertical();
        float available = limits.maxInline(mode);
        int cols = columns(available);
        if (!Float.isFinite(available)) available = Math.max(limits.minInline(mode), cols * minimum + (cols - 1) * columnGap);
        float gap = cols == 1 ? 0 : Math.min(columnGap, available / (cols - 1));
        float width = Math.max(0, (available - gap * (cols - 1)) / cols);
        float[] heights = new float[(items.size() - 1) / cols + 1];
        float total = (heights.length - 1) * rowGap;
        for (int row = 0; row < heights.length; row++) {
            int start = row * cols, end = Math.min(items.size(), start + cols);
            float height = 0;
            if (uniform && end > start + 1) {
                for (int i = start; i < end; i++) {
                    height = Math.max(height, cx.intrinsic(items.get(i), IntrinsicKind.MAX_BLOCK, width));
                }
            }
            var cell = BoxConstraints.fromLogical(mode, width, width, height, Float.POSITIVE_INFINITY);
            for (int i = start; i < end; i++) {
                height = Math.max(height, cx.layout(items.get(i), cell).blockSize(mode));
            }
            heights[row] = height;
            total += height;
        }
        var size = AdaptiveLayout.constrain(limits, vertical, available, total);
        boolean reverse = AdaptiveLayout.reverseX(this, mode);
        float block = 0;
        for (int i = 0; i < items.size(); i++) {
            AdaptiveLayout.place(cx, items.get(i), size, vertical, reverse, (i % cols) * (width + gap), block);
            if (i % cols == cols - 1) block += heights[i / cols] + rowGap;
        }
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Combines inline track preferences or the tallest contribution of each row.
    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float cross) {
        if (children().isEmpty()) return 0;
        if (AdaptiveLayout.inline(kind)) {
            int count = Math.min(children().size(), kind == IntrinsicKind.MIN_INLINE ? minColumns : maxColumns);
            float width = minimum;
            for (var item : children()) width = Math.max(width, cx.intrinsic(item));
            return count * width + (count - 1) * columnGap;
        }
        int cols = columns(cross);
        float height = 0, row = 0;
        for (int i = 0; i < children().size(); i++) {
            if (i > 0 && i % cols == 0) {
                height += row + rowGap;
                row = 0;
            }
            row = Math.max(row, cx.intrinsic(children().get(i)));
        }
        return height + row;
    }
}
