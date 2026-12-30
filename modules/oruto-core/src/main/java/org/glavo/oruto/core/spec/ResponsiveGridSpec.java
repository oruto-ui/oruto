package org.glavo.oruto.core.spec;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.ResponsiveGrid;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link ResponsiveGrid}.
@NotNullByDefault
public final class ResponsiveGridSpec extends AbstractWidgetSpec<ResponsiveGridSpec> {
    /// Minimum column width in logical units.
    private final float minColumnWidth;
    /// Optional column gap.
    private final @Nullable Float columnGap;
    /// Optional row gap.
    private final @Nullable Float rowGap;
    /// Optional minimum column count.
    private final @Nullable Integer minColumns;
    /// Optional maximum column count.
    private final @Nullable Integer maxColumns;
    /// Whether rows share a uniform height.
    private final boolean uniformRowHeight;
    /// Ordered child specs.
    private final @Unmodifiable List<WidgetSpec> children;

    /// Full immutable constructor.
    private ResponsiveGridSpec(WidgetModifiers modifiers, float minColumnWidth,
                               @Nullable Float columnGap, @Nullable Float rowGap,
                               @Nullable Integer minColumns, @Nullable Integer maxColumns,
                               boolean uniformRowHeight, @Unmodifiable List<WidgetSpec> children) {
        super(modifiers);
        this.minColumnWidth = minColumnWidth;
        this.columnGap = columnGap;
        this.rowGap = rowGap;
        this.minColumns = minColumns;
        this.maxColumns = maxColumns;
        this.uniformRowHeight = uniformRowHeight;
        this.children = children;
    }

    /// Creates a responsive grid spec with {@code minColumnWidth}.
    public static ResponsiveGridSpec of(float minColumnWidth, WidgetSpec... children) {
        return new ResponsiveGridSpec(WidgetModifiers.EMPTY, minColumnWidth, null, null, null, null, false, List.of(children));
    }

    @Override
    protected ResponsiveGridSpec withModifiers(WidgetModifiers next) {
        return new ResponsiveGridSpec(next, minColumnWidth, columnGap, rowGap, minColumns, maxColumns, uniformRowHeight, children);
    }

    /// Returns a copy with uniform column and row gap.
    public ResponsiveGridSpec gap(float gap) {
        return new ResponsiveGridSpec(modifiers, minColumnWidth, gap, gap, minColumns, maxColumns, uniformRowHeight, children);
    }

    /// Returns a copy with distinct column and row gaps.
    public ResponsiveGridSpec gaps(float columnGap, float rowGap) {
        return new ResponsiveGridSpec(modifiers, minColumnWidth, columnGap, rowGap, minColumns, maxColumns, uniformRowHeight, children);
    }

    /// Returns a copy with minimum column count.
    public ResponsiveGridSpec minColumns(int count) {
        return new ResponsiveGridSpec(modifiers, minColumnWidth, columnGap, rowGap, count, maxColumns, uniformRowHeight, children);
    }

    /// Returns a copy with maximum column count.
    public ResponsiveGridSpec maxColumns(int count) {
        return new ResponsiveGridSpec(modifiers, minColumnWidth, columnGap, rowGap, minColumns, count, uniformRowHeight, children);
    }

    /// Returns a copy toggling uniform row height.
    public ResponsiveGridSpec uniformRowHeight(boolean enabled) {
        return new ResponsiveGridSpec(modifiers, minColumnWidth, columnGap, rowGap, minColumns, maxColumns, enabled, children);
    }

    /// Returns a copy replacing children.
    public ResponsiveGridSpec children(WidgetSpec... children) {
        return children(List.of(children));
    }

    /// Returns a copy replacing children from a list snapshot.
    public ResponsiveGridSpec children(List<? extends WidgetSpec> children) {
        return new ResponsiveGridSpec(modifiers, minColumnWidth, columnGap, rowGap, minColumns, maxColumns, uniformRowHeight, List.copyOf(children));
    }

    @Override
    protected Widget createWidget() {
        var materialized = new ArrayList<Widget>(children.size());
        for (var child : children) materialized.add(child.materialize());
        var grid = ResponsiveGrid.of(minColumnWidth, materialized);
        if (columnGap != null) grid.columnGap(columnGap);
        if (rowGap != null) grid.rowGap(rowGap);
        if (minColumns != null) grid.minColumns(minColumns);
        if (maxColumns != null) grid.maxColumns(maxColumns);
        if (uniformRowHeight) grid.uniformRowHeight(true);
        return grid;
    }
}
