package org.glavo.oruto.charts;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link SubplotGridWidget}.
@NotNullByDefault
public final class SubplotGrid extends AbstractWidgetSpec<SubplotGrid> {
    /// Grid row count.
    private final int rows;
    /// Grid column count.
    private final int cols;
    /// Ordered chart specifications indexed row-major (`rows * cols`).
    private final @Unmodifiable List<@Nullable CartesianChart> cells;
    /// Optional row height weights.
    private final float @Nullable [] rowWeights;
    /// Optional column width weights.
    private final float @Nullable [] colWeights;
    /// Optional spacing between subplots.
    private final @Nullable Float gap;
    /// Optional shared X axis flag.
    private final @Nullable Boolean sharedXAxes;
    /// Optional shared crosshair flag.
    private final @Nullable Boolean sharedCrosshair;
    /// Optional aligned margins flag.
    private final @Nullable Boolean alignColumnMargins;
    /// Optional shared range slider flag.
    private final @Nullable Boolean rangeSlider;

    /// Full immutable constructor.
    private SubplotGrid(
            WidgetModifiers modifiers,
            int rows,
            int cols,
            @Unmodifiable List<@Nullable CartesianChart> cells,
            float @Nullable [] rowWeights,
            float @Nullable [] colWeights,
            @Nullable Float gap,
            @Nullable Boolean sharedXAxes,
            @Nullable Boolean sharedCrosshair,
            @Nullable Boolean alignColumnMargins,
            @Nullable Boolean rangeSlider
    ) {
        super(modifiers);
        this.rows = rows;
        this.cols = cols;
        this.cells = cells;
        this.rowWeights = rowWeights;
        this.colWeights = colWeights;
        this.gap = gap;
        this.sharedXAxes = sharedXAxes;
        this.sharedCrosshair = sharedCrosshair;
        this.alignColumnMargins = alignColumnMargins;
        this.rangeSlider = rangeSlider;
    }

    /// Creates an empty {@code rows × cols} subplot grid description.
    public static SubplotGrid of(int rows, int cols) {
        var empty = new java.util.ArrayList<@Nullable CartesianChart>(rows * cols);
        for (int i = 0; i < rows * cols; i++) empty.add(null);
        return new SubplotGrid(WidgetModifiers.EMPTY, rows, cols,
                java.util.Collections.unmodifiableList(empty),
                null, null, null, null, null, null, null);
    }

    /// Creates a vertical stack of declarative {@link CartesianChart} subplots.
    public static SubplotGrid vertical(CartesianChart... charts) {
        return vertical(List.of(charts));
    }

    /// Creates a vertical stack of declarative {@link CartesianChart} subplots.
    public static SubplotGrid vertical(List<CartesianChart> charts) {
        Objects.requireNonNull(charts, "charts");
        if (charts.isEmpty()) throw new IllegalArgumentException("SubplotGrid requires at least one chart");
        return new SubplotGrid(WidgetModifiers.EMPTY, charts.size(), 1, List.copyOf(charts),
                null, null, null, null, null, null, null);
    }

    @Override
    protected SubplotGrid withModifiers(WidgetModifiers next) {
        return new SubplotGrid(next, rows, cols, cells, rowWeights, colWeights,
                gap, sharedXAxes, sharedCrosshair, alignColumnMargins, rangeSlider);
    }

    /// Returns a copy placing {@code chart} at {@code (row, col)}.
    public SubplotGrid cell(int row, int col, CartesianChart chart) {
        Objects.checkIndex(row, rows);
        Objects.checkIndex(col, cols);
        var copy = new java.util.ArrayList<@Nullable CartesianChart>(cells);
        copy.set(row * cols + col, Objects.requireNonNull(chart, "chart"));
        return new SubplotGrid(modifiers, rows, cols, java.util.Collections.unmodifiableList(copy),
                rowWeights, colWeights, gap, sharedXAxes, sharedCrosshair, alignColumnMargins, rangeSlider);
    }

    /// Returns a copy setting relative row height weights.
    public SubplotGrid rowWeights(float... weights) {
        return new SubplotGrid(modifiers, rows, cols, cells, weights.clone(), colWeights,
                gap, sharedXAxes, sharedCrosshair, alignColumnMargins, rangeSlider);
    }

    /// Returns a copy setting relative column width weights.
    public SubplotGrid colWeights(float... weights) {
        return new SubplotGrid(modifiers, rows, cols, cells, rowWeights, weights.clone(),
                gap, sharedXAxes, sharedCrosshair, alignColumnMargins, rangeSlider);
    }

    /// Returns a copy setting spacing between adjacent subplots.
    public SubplotGrid gap(float logicalPx) {
        return new SubplotGrid(modifiers, rows, cols, cells, rowWeights, colWeights,
                logicalPx, sharedXAxes, sharedCrosshair, alignColumnMargins, rangeSlider);
    }

    /// Returns a copy toggling shared X range signals per column.
    public SubplotGrid sharedXAxes(boolean enabled) {
        return new SubplotGrid(modifiers, rows, cols, cells, rowWeights, colWeights,
                gap, enabled, sharedCrosshair, alignColumnMargins, rangeSlider);
    }

    /// Returns a copy toggling shared crosshair hover signals per column.
    public SubplotGrid sharedCrosshair(boolean enabled) {
        return new SubplotGrid(modifiers, rows, cols, cells, rowWeights, colWeights,
                gap, sharedXAxes, enabled, alignColumnMargins, rangeSlider);
    }

    /// Returns a copy toggling aligned left/right axis margins per column.
    public SubplotGrid alignColumnMargins(boolean enabled) {
        return new SubplotGrid(modifiers, rows, cols, cells, rowWeights, colWeights,
                gap, sharedXAxes, sharedCrosshair, enabled, rangeSlider);
    }

    /// Returns a copy toggling a shared range slider beneath vertical stacks.
    public SubplotGrid rangeSlider(boolean enabled) {
        return new SubplotGrid(modifiers, rows, cols, cells, rowWeights, colWeights,
                gap, sharedXAxes, sharedCrosshair, alignColumnMargins, enabled);
    }

    @Override
    protected Widget createWidget() {
        var grid = SubplotGridWidget.of(rows, cols);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                @Nullable var chart = cells.get(r * cols + c);
                if (chart != null) {
                    grid.cell(r, c, (CartesianChartWidget) chart.materialize());
                }
            }
        }
        if (rowWeights != null) grid.rowWeights(rowWeights);
        if (colWeights != null) grid.colWeights(colWeights);
        if (gap != null) grid.gap(gap);
        if (sharedXAxes != null) grid.sharedXAxes(sharedXAxes);
        if (sharedCrosshair != null) grid.sharedCrosshair(sharedCrosshair);
        if (alignColumnMargins != null) grid.alignColumnMargins(alignColumnMargins);
        if (rangeSlider != null) grid.rangeSlider(rangeSlider);
        return grid;
    }
}
