package org.glavo.oruto.charts;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Plotly-style aligned multi-subplot grid supporting shared X domains, synced crosshairs,
/// pixel-exact column Y-axis margin alignment, an optional {@link RangeSliderStripWidget}, and unified vector PDF export.
@NotNullByDefault
public final class SubplotGridWidget extends Component {
    /// Grid row count.
    private final int rows;
    /// Grid column count.
    private final int cols;
    /// Cell chart assignments indexed as {@code row * cols + col}.
    private final @Nullable CartesianChartWidget[] cells;
    /// Relative row height weights.
    private float[] rowWeights;
    /// Relative column width weights.
    private float[] colWeights;
    /// Gap between cells in logical pixels.
    private float gap = 6f;
    /// Whether charts in each column share a single X range signal.
    private boolean sharedXAxes = true;
    /// Whether charts in each column share a single hover X crosshair signal.
    private boolean sharedCrosshair = true;
    /// Whether vertical axis margins align to the widest requirement per column.
    private boolean alignColumnMargins = true;
    /// Whether to append a shared {@link RangeSliderStripWidget} beneath a single-column vertical stack.
    private boolean rangeSlider;
    /// Per-column shared X range signals created during wiring.
    private final List<Signal<@Nullable AxisRange>> columnXSignals;
    /// Per-column shared hover X signals created during wiring.
    private final List<Signal<@Nullable Double>> columnHoverSignals;

    /// Initializes an empty {@code rows x cols} subplot grid.
    private SubplotGridWidget(int rows, int cols) {
        if (rows <= 0 || cols <= 0) {
            throw new IllegalArgumentException("SubplotGridWidget dimensions must be positive");
        }
        this.rows = rows;
        this.cols = cols;
        this.cells = new CartesianChartWidget[rows * cols];
        this.rowWeights = new float[rows];
        this.colWeights = new float[cols];
        for (int r = 0; r < rows; r++) this.rowWeights[r] = 1f;
        for (int c = 0; c < cols; c++) this.colWeights[c] = 1f;
        this.columnXSignals = new ArrayList<>(cols);
        this.columnHoverSignals = new ArrayList<>(cols);
        for (int c = 0; c < cols; c++) {
            columnXSignals.add(Signal.of(null));
            columnHoverSignals.add(Signal.of(null));
        }
    }

    /// Creates a blank {@code rows x cols} subplot grid.
    public static SubplotGridWidget of(int rows, int cols) {
        return new SubplotGridWidget(rows, cols);
    }

    /// Creates a single-column vertical stack of subplots with shared X axes, crosshair, and aligned margins.
    public static SubplotGridWidget vertical(List<CartesianChartWidget> charts) {
        Objects.requireNonNull(charts, "charts");
        if (charts.isEmpty()) throw new IllegalArgumentException("SubplotGridWidget requires at least one chart");
        var grid = new SubplotGridWidget(charts.size(), 1);
        for (int r = 0; r < charts.size(); r++) {
            grid.cell(r, 0, charts.get(r));
        }
        return grid;
    }

    /// Varargs convenience factory for {@link #vertical(List)}.
    public static SubplotGridWidget vertical(CartesianChartWidget... charts) {
        return vertical(List.of(charts));
    }

    /// Places a chart at {@code (row, col)}.
    public SubplotGridWidget cell(int row, int col, CartesianChartWidget chart) {
        Objects.checkIndex(row, rows);
        Objects.checkIndex(col, cols);
        cells[row * cols + col] = Objects.requireNonNull(chart, "chart");
        return this;
    }

    /// Sets relative height weights for each row.
    public SubplotGridWidget rowWeights(float... weights) {
        if (weights.length != rows) throw new IllegalArgumentException("Expected " + rows + " row weights");
        this.rowWeights = weights.clone();
        return this;
    }

    /// Sets relative width weights for each column.
    public SubplotGridWidget colWeights(float... weights) {
        if (weights.length != cols) throw new IllegalArgumentException("Expected " + cols + " col weights");
        this.colWeights = weights.clone();
        return this;
    }

    /// Sets spacing between adjacent subplot cells in logical pixels.
    public SubplotGridWidget gap(float logicalPx) {
        this.gap = Math.max(0f, logicalPx);
        return this;
    }

    /// Enables or disables shared X range signals per column.
    public SubplotGridWidget sharedXAxes(boolean enabled) {
        this.sharedXAxes = enabled;
        return this;
    }

    /// Enables or disables shared crosshair hover signals per column.
    public SubplotGridWidget sharedCrosshair(boolean enabled) {
        this.sharedCrosshair = enabled;
        return this;
    }

    /// Enables or disables pixel-exact left/right axis margin alignment per column.
    public SubplotGridWidget alignColumnMargins(boolean enabled) {
        this.alignColumnMargins = enabled;
        return this;
    }

    /// Enables or disables a shared {@link RangeSliderStripWidget} beneath single-column vertical stacks.
    public SubplotGridWidget rangeSlider(boolean enabled) {
        this.rangeSlider = enabled;
        return this;
    }

    /// Wires shared column signals and margin synchronization listeners, then builds the flex layout.
    @Override
    protected Widget build(BuildContext cx) {
        wireColumns();

        var rootCol = FlexWidget.create(FlexDirection.BLOCK).gap(gap).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        var rowWidgets = new ArrayList<Widget>(rows + 1);
        for (int r = 0; r < rows; r++) {
            float weight = Math.max(0.05f, rowWeights[r]);
            if (cols == 1) {
                @Nullable CartesianChartWidget chart = cells[r];
                Widget slot = chart != null ? chart : BoxWidget.create();
                rowWidgets.add(FlexLayoutData.grow(weight).applyTo(slot));
            } else {
                var row = RowWidget.create().gap(gap).crossAxisAlignment(CrossAxisAlignment.STRETCH);
                var colWidgets = new ArrayList<Widget>(cols);
                for (int c = 0; c < cols; c++) {
                    @Nullable CartesianChartWidget chart = cells[r * cols + c];
                    Widget slot = chart != null ? chart : BoxWidget.create();
                    colWidgets.add(FlexLayoutData.grow(Math.max(0.05f, colWeights[c])).applyTo(slot));
                }
                row.children(colWidgets.toArray(Widget[]::new));
                rowWidgets.add(FlexLayoutData.grow(weight).applyTo(row));
            }
        }
        if (rangeSlider && cols == 1 && cells[0] != null) {
            var primary = Objects.requireNonNull(cells[0]);
            var strip = RangeSliderStripWidget.of(primary.modelSource(), columnXSignals.getFirst())
                    .hiddenTraces(primary.hiddenTracesSignal())
                    .height(44f);
            rowWidgets.add(strip);
        }
        rootCol.children(rowWidgets.toArray(Widget[]::new));
        return rootCol;
    }

    /// Captures all subplots aligned in a single immutable vector {@link Scene} ready for {@code :oruto-print}.
    public Scene snapshotScene(Size logicalSize) {
        var env = environment();
        var theme = Theme.from(env);
        var fonts = env.get(TextWidget.FONTS);
        var locale = env.get(Environment.LOCALE);
        float totalW = logicalSize.width();
        float totalH = logicalSize.height();
        float colGapTotal = Math.max(0, cols - 1) * gap;
        float rowGapTotal = Math.max(0, rows - 1) * gap;
        float availW = Math.max(40f, totalW - colGapTotal);
        float availH = Math.max(40f, totalH - rowGapTotal);

        float sumRowW = 0f, sumColW = 0f;
        for (float rw : rowWeights) sumRowW += Math.max(0.05f, rw);
        for (float cw : colWeights) sumColW += Math.max(0.05f, cw);

        // First compute natural margins per column so exported PDF axes align verbatim in one pass.
        float[] colLeft = new float[cols];
        float[] colRight = new float[cols];
        if (alignColumnMargins) {
            for (int c = 0; c < cols; c++) {
                float cellW = availW * (Math.max(0.05f, colWeights[c]) / sumColW);
                for (int r = 0; r < rows; r++) {
                    @Nullable CartesianChartWidget chart = cells[r * cols + c];
                    if (chart == null) continue;
                    float cellH = availH * (Math.max(0.05f, rowWeights[r]) / sumRowW);
                    var probeState = new ChartViewState(chart.activeXRange(), chart.activeYRange(),
                            chart.activeSecondaryYRange(),
                            chart.hiddenTraceIds(), null, null, null, false, chart.activeSelection(), 0f, 0f);
                    var probeRef = new ChartLayout[1];
                    DisplayList.record(probeCanvas -> probeRef[0] = ChartRenderer.renderInto(
                            probeCanvas, chart.modelSource().peek(), new Rect(0f, 0f, cellW, cellH),
                            theme, fonts, locale, probeState, ChartTool.ZOOM_BOX, false, -1, false));
                    if (probeRef[0] != null) {
                        colLeft[c] = Math.max(colLeft[c], probeRef[0].naturalLeftMargin);
                        colRight[c] = Math.max(colRight[c], probeRef[0].naturalRightMargin);
                    }
                }
            }
        }

        float[] finalLeft = colLeft;
        float[] finalRight = colRight;
        float finalSumRowW = sumRowW;
        float finalSumColW = sumColW;
        var list = DisplayList.record(canvas -> {
            float ry = 0f;
            for (int r = 0; r < rows; r++) {
                float cellH = availH * (Math.max(0.05f, rowWeights[r]) / finalSumRowW);
                float cx = 0f;
                for (int c = 0; c < cols; c++) {
                    float cellW = availW * (Math.max(0.05f, colWeights[c]) / finalSumColW);
                    @Nullable CartesianChartWidget chart = cells[r * cols + c];
                    if (chart != null) {
                        var state = new ChartViewState(chart.activeXRange(), chart.activeYRange(),
                                chart.activeSecondaryYRange(),
                                chart.hiddenTraceIds(), null, null, null, false,
                                chart.activeSelection(), finalLeft[c], finalRight[c]);
                        float ox = cx, oy = ry;
                        canvas.withTransform(new org.glavo.oruto.base.geometry.Affine(1f, 0f, ox, 0f, 1f, oy),
                                sub -> ChartRenderer.renderInto(sub, chart.modelSource().peek(),
                                        new Rect(0f, 0f, cellW, cellH), theme, fonts, locale,
                                        state, ChartTool.ZOOM_BOX, false, -1, false));
                    }
                    cx += cellW + gap;
                }
                ry += cellH + gap;
            }
        });
        return Scene.of(0L, logicalSize, 1f, theme.palette().canvas(), new DisplayListNode(1L, Point.ZERO, list));
    }

    /// Binds per-column shared X/hover signals and installs margin synchronization hooks.
    private void wireColumns() {
        for (int c = 0; c < cols; c++) {
            int col = c;
            var xSig = columnXSignals.get(col);
            var hSig = columnHoverSignals.get(col);
            for (int r = 0; r < rows; r++) {
                @Nullable CartesianChartWidget chart = cells[r * cols + col];
                if (chart == null) continue;
                if (sharedXAxes) chart.xRange(xSig);
                if (sharedCrosshair) chart.hoverX(hSig);
                if (alignColumnMargins) {
                    chart.onNaturalMarginsChange(() -> syncColumnMargins(col));
                }
            }
        }
    }

    /// Recomputes maximum required natural left/right margins across all charts in {@code col}.
    private void syncColumnMargins(int col) {
        float maxLeft = 0f;
        float maxRight = 0f;
        for (int r = 0; r < rows; r++) {
            @Nullable CartesianChartWidget chart = cells[r * cols + col];
            if (chart == null) continue;
            @Nullable ChartLayout layout = chart.lastLayout();
            if (layout != null) {
                maxLeft = Math.max(maxLeft, layout.naturalLeftMargin);
                maxRight = Math.max(maxRight, layout.naturalRightMargin);
            }
        }
        if (maxLeft > 0f || maxRight > 0f) {
            for (int r = 0; r < rows; r++) {
                @Nullable CartesianChartWidget chart = cells[r * cols + col];
                if (chart != null) chart.minMargins(maxLeft, maxRight);
            }
        }
    }
}
