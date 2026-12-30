package org.glavo.oruto.core.spec;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Grid;
import org.glavo.oruto.core.widgets.GridAutoFlow;
import org.glavo.oruto.core.widgets.GridCellAlign;
import org.glavo.oruto.core.widgets.GridPlacement;
import org.glavo.oruto.core.widgets.GridTrack;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link Grid}.
@NotNullByDefault
public final class GridSpec extends AbstractWidgetSpec<GridSpec> {
    /// Explicit column track definitions.
    private final @Unmodifiable List<GridTrack> columns;
    /// Explicit row track definitions.
    private final @Unmodifiable List<GridTrack> rows;
    /// Optional implicit column track definition.
    private final @Nullable GridTrack autoColumns;
    /// Optional implicit row track definition.
    private final @Nullable GridTrack autoRows;
    /// Optional column gap.
    private final @Nullable Float columnGap;
    /// Optional row gap.
    private final @Nullable Float rowGap;
    /// Optional auto-flow strategy.
    private final @Nullable GridAutoFlow autoFlow;
    /// Optional default horizontal alignment.
    private final @Nullable GridCellAlign defaultHorizontalAlign;
    /// Optional default vertical alignment.
    private final @Nullable GridCellAlign defaultVerticalAlign;
    /// Ordered immutable child specifications.
    private final @Unmodifiable List<WidgetSpec> cells;

    /// Full immutable constructor.
    private GridSpec(
            WidgetModifiers modifiers,
            @Unmodifiable List<GridTrack> columns,
            @Unmodifiable List<GridTrack> rows,
            @Nullable GridTrack autoColumns,
            @Nullable GridTrack autoRows,
            @Nullable Float columnGap,
            @Nullable Float rowGap,
            @Nullable GridAutoFlow autoFlow,
            @Nullable GridCellAlign defaultHorizontalAlign,
            @Nullable GridCellAlign defaultVerticalAlign,
            @Unmodifiable List<WidgetSpec> cells
    ) {
        super(modifiers);
        this.columns = columns;
        this.rows = rows;
        this.autoColumns = autoColumns;
        this.autoRows = autoRows;
        this.columnGap = columnGap;
        this.rowGap = rowGap;
        this.autoFlow = autoFlow;
        this.defaultHorizontalAlign = defaultHorizontalAlign;
        this.defaultVerticalAlign = defaultVerticalAlign;
        this.cells = cells;
    }

    /// Creates an empty grid specification.
    public static GridSpec create() {
        return new GridSpec(WidgetModifiers.EMPTY, List.of(), List.of(), null, null, null, null, null, null, null, List.of());
    }

    /// Creates a grid specification with explicit column tracks.
    public static GridSpec of(GridTrack... columns) {
        return create().columns(columns);
    }

    /// Creates a grid specification with explicit column tracks from a list snapshot.
    public static GridSpec of(List<? extends GridTrack> columns) {
        return create().columns(columns);
    }

    /// Wraps {@code child} with {@code placement} metadata for inclusion in {@link #cells}.
    public static GridPlacementSpec cellSpec(WidgetSpec child, GridPlacement placement) {
        return GridPlacementSpec.of(child, placement);
    }

    @Override
    protected GridSpec withModifiers(WidgetModifiers next) {
        return new GridSpec(next, columns, rows, autoColumns, autoRows, columnGap, rowGap, autoFlow,
                defaultHorizontalAlign, defaultVerticalAlign, cells);
    }

    /// Returns a copy with explicit column tracks.
    public GridSpec columns(GridTrack... tracks) {
        return columns(List.of(tracks));
    }

    /// Returns a copy with explicit column tracks from a list snapshot.
    public GridSpec columns(List<? extends GridTrack> tracks) {
        return new GridSpec(modifiers, GridTrack.copyOf(tracks), rows, autoColumns, autoRows, columnGap, rowGap,
                autoFlow, defaultHorizontalAlign, defaultVerticalAlign, cells);
    }

    /// Returns a copy with explicit row tracks.
    public GridSpec rows(GridTrack... tracks) {
        return rows(List.of(tracks));
    }

    /// Returns a copy with explicit row tracks from a list snapshot.
    public GridSpec rows(List<? extends GridTrack> tracks) {
        return new GridSpec(modifiers, columns, GridTrack.copyOf(tracks), autoColumns, autoRows, columnGap, rowGap,
                autoFlow, defaultHorizontalAlign, defaultVerticalAlign, cells);
    }

    /// Returns a copy setting the implicit column track definition.
    public GridSpec autoColumns(GridTrack track) {
        return new GridSpec(modifiers, columns, rows, Objects.requireNonNull(track, "track"), autoRows, columnGap, rowGap,
                autoFlow, defaultHorizontalAlign, defaultVerticalAlign, cells);
    }

    /// Returns a copy setting the implicit row track definition.
    public GridSpec autoRows(GridTrack track) {
        return new GridSpec(modifiers, columns, rows, autoColumns, Objects.requireNonNull(track, "track"), columnGap, rowGap,
                autoFlow, defaultHorizontalAlign, defaultVerticalAlign, cells);
    }

    /// Returns a copy with uniform column and row gaps.
    public GridSpec gap(float value) {
        return new GridSpec(modifiers, columns, rows, autoColumns, autoRows, value, value,
                autoFlow, defaultHorizontalAlign, defaultVerticalAlign, cells);
    }

    /// Returns a copy setting column gap.
    public GridSpec columnGap(float value) {
        return new GridSpec(modifiers, columns, rows, autoColumns, autoRows, value, rowGap,
                autoFlow, defaultHorizontalAlign, defaultVerticalAlign, cells);
    }

    /// Returns a copy setting row gap.
    public GridSpec rowGap(float value) {
        return new GridSpec(modifiers, columns, rows, autoColumns, autoRows, columnGap, value,
                autoFlow, defaultHorizontalAlign, defaultVerticalAlign, cells);
    }

    /// Returns a copy setting the auto-flow strategy.
    public GridSpec autoFlow(GridAutoFlow flow) {
        return new GridSpec(modifiers, columns, rows, autoColumns, autoRows, columnGap, rowGap,
                Objects.requireNonNull(flow, "flow"), defaultHorizontalAlign, defaultVerticalAlign, cells);
    }

    /// Returns a copy setting default horizontal and vertical cell alignments.
    public GridSpec align(GridCellAlign horizontal, GridCellAlign vertical) {
        return new GridSpec(modifiers, columns, rows, autoColumns, autoRows, columnGap, rowGap, autoFlow,
                Objects.requireNonNull(horizontal, "horizontal"), Objects.requireNonNull(vertical, "vertical"), cells);
    }

    /// Returns a copy appending {@code child} with {@code placement}.
    public GridSpec cell(WidgetSpec child, GridPlacement placement) {
        var next = new ArrayList<WidgetSpec>(cells.size() + 1);
        next.addAll(cells);
        next.add(GridPlacementSpec.of(child, placement));
        return new GridSpec(modifiers, columns, rows, autoColumns, autoRows, columnGap, rowGap, autoFlow,
                defaultHorizontalAlign, defaultVerticalAlign, List.copyOf(next));
    }

    /// Returns a copy replacing cells in document order.
    public GridSpec cells(WidgetSpec... children) {
        return cells(List.of(children));
    }

    /// Returns a copy replacing cells from a list snapshot.
    public GridSpec cells(List<? extends WidgetSpec> children) {
        return new GridSpec(modifiers, columns, rows, autoColumns, autoRows, columnGap, rowGap, autoFlow,
                defaultHorizontalAlign, defaultVerticalAlign, List.copyOf(children));
    }

    @Override
    protected Widget createWidget() {
        var grid = Grid.create();
        if (!columns.isEmpty()) grid.columns(columns);
        if (!rows.isEmpty()) grid.rows(rows);
        if (autoColumns != null) grid.autoColumns(autoColumns);
        if (autoRows != null) grid.autoRows(autoRows);
        if (columnGap != null) grid.columnGap(columnGap);
        if (rowGap != null) grid.rowGap(rowGap);
        if (autoFlow != null) grid.autoFlow(autoFlow);
        if (defaultHorizontalAlign != null) grid.defaultHorizontalAlign(defaultHorizontalAlign);
        if (defaultVerticalAlign != null) grid.defaultVerticalAlign(defaultVerticalAlign);
        if (!cells.isEmpty()) grid.children(cells);
        return grid;
    }
}
