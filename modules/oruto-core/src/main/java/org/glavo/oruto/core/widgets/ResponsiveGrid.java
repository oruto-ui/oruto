package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link ResponsiveGridWidget}.
@NotNullByDefault
public final class ResponsiveGrid extends AbstractWidgetSpec<ResponsiveGrid> {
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
    /// Optional override toggling uniform row height (null keeps {@link ResponsiveGridWidget}'s default).
    private final @Nullable Boolean uniformRowHeight;
    /// Ordered child specs.
    private final @Unmodifiable List<WidgetSpec> children;

    /// Full immutable constructor.
    private ResponsiveGrid(WidgetModifiers modifiers, float minColumnWidth,
                               @Nullable Float columnGap, @Nullable Float rowGap,
                               @Nullable Integer minColumns, @Nullable Integer maxColumns,
                               @Nullable Boolean uniformRowHeight, @Unmodifiable List<WidgetSpec> children) {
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
    public static ResponsiveGrid of(float minColumnWidth, WidgetSpec... children) {
        return new ResponsiveGrid(WidgetModifiers.EMPTY, minColumnWidth, null, null, null, null, null, List.of(children));
    }

    @Override
    protected ResponsiveGrid withModifiers(WidgetModifiers next) {
        return new ResponsiveGrid(next, minColumnWidth, columnGap, rowGap, minColumns, maxColumns, uniformRowHeight, children);
    }

    /// Returns a copy with uniform column and row gap.
    public ResponsiveGrid gap(float gap) {
        return new ResponsiveGrid(modifiers, minColumnWidth, gap, gap, minColumns, maxColumns, uniformRowHeight, children);
    }

    /// Returns a copy with distinct column and row gaps.
    public ResponsiveGrid gaps(float columnGap, float rowGap) {
        return new ResponsiveGrid(modifiers, minColumnWidth, columnGap, rowGap, minColumns, maxColumns, uniformRowHeight, children);
    }

    /// Returns a copy with minimum column count.
    public ResponsiveGrid minColumns(int count) {
        return new ResponsiveGrid(modifiers, minColumnWidth, columnGap, rowGap, count, maxColumns, uniformRowHeight, children);
    }

    /// Returns a copy with maximum column count.
    public ResponsiveGrid maxColumns(int count) {
        return new ResponsiveGrid(modifiers, minColumnWidth, columnGap, rowGap, minColumns, count, uniformRowHeight, children);
    }

    /// Returns a copy toggling uniform row height.
    public ResponsiveGrid uniformRowHeight(boolean enabled) {
        return new ResponsiveGrid(modifiers, minColumnWidth, columnGap, rowGap, minColumns, maxColumns, enabled, children);
    }

    /// Returns a copy replacing children.
    public ResponsiveGrid children(WidgetSpec... children) {
        return children(List.of(children));
    }

    /// Returns a copy replacing children from a list snapshot.
    public ResponsiveGrid children(List<? extends WidgetSpec> children) {
        return new ResponsiveGrid(modifiers, minColumnWidth, columnGap, rowGap, minColumns, maxColumns, uniformRowHeight, List.copyOf(children));
    }

    @Override
    protected Widget createWidget() {
        var materialized = new ArrayList<Widget>(children.size());
        for (var child : children) materialized.add(child.materialize());
        var grid = ResponsiveGridWidget.of(minColumnWidth, materialized);
        if (columnGap != null) grid.columnGap(columnGap);
        if (rowGap != null) grid.rowGap(rowGap);
        if (minColumns != null) grid.minColumns(minColumns);
        if (maxColumns != null) grid.maxColumns(maxColumns);
        if (uniformRowHeight != null) grid.uniformRowHeight(uniformRowHeight);
        return grid;
    }
}
