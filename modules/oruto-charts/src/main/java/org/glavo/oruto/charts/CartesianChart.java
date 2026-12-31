package org.glavo.oruto.charts;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link CartesianChartWidget}.
@NotNullByDefault
public final class CartesianChart extends AbstractWidgetSpec<CartesianChart> {
    /// Reactive plot model source.
    private final ReadableSignal<CartesianPlotModel> model;
    /// Optional shared X range signal.
    private final @Nullable Signal<@Nullable AxisRange> xRange;
    /// Optional shared primary Y range signal.
    private final @Nullable Signal<@Nullable AxisRange> yRange;
    /// Optional shared secondary Y range signal.
    private final @Nullable Signal<@Nullable AxisRange> secondaryYRange;
    /// Optional shared crosshair hover X coordinate signal.
    private final @Nullable Signal<@Nullable Double> hoverX;
    /// Optional initial drag tool.
    private final @Nullable ChartTool tool;
    /// Optional PDF export callback.
    private final @Nullable Consumer<Scene> onExportPDF;
    /// Optional render stats callback.
    private final @Nullable Consumer<ChartRenderStats> onStats;
    /// Optional shared selection signal.
    private final @Nullable Signal<@Nullable ChartSelection> selection;
    /// Optional selection change listener.
    private final @Nullable Consumer<@Nullable ChartSelection> onSelectionChange;

    /// Full immutable constructor.
    private CartesianChart(
            WidgetModifiers modifiers,
            ReadableSignal<CartesianPlotModel> model,
            @Nullable Signal<@Nullable AxisRange> xRange,
            @Nullable Signal<@Nullable AxisRange> yRange,
            @Nullable Signal<@Nullable AxisRange> secondaryYRange,
            @Nullable Signal<@Nullable Double> hoverX,
            @Nullable ChartTool tool,
            @Nullable Consumer<Scene> onExportPDF,
            @Nullable Consumer<ChartRenderStats> onStats,
            @Nullable Signal<@Nullable ChartSelection> selection,
            @Nullable Consumer<@Nullable ChartSelection> onSelectionChange
    ) {
        super(modifiers);
        this.model = Objects.requireNonNull(model, "model");
        this.xRange = xRange;
        this.yRange = yRange;
        this.secondaryYRange = secondaryYRange;
        this.hoverX = hoverX;
        this.tool = tool;
        this.onExportPDF = onExportPDF;
        this.onStats = onStats;
        this.selection = selection;
        this.onSelectionChange = onSelectionChange;
    }

    /// Creates a declarative chart from a static {@link CartesianPlotModel}.
    public static CartesianChart of(CartesianPlotModel model) {
        return controlled(Signal.of(Objects.requireNonNull(model, "model")));
    }

    /// Creates a declarative chart driven by a reactive {@link CartesianPlotModel} signal.
    public static CartesianChart controlled(ReadableSignal<CartesianPlotModel> model) {
        return new CartesianChart(WidgetModifiers.EMPTY, model,
                null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected CartesianChart withModifiers(WidgetModifiers next) {
        return new CartesianChart(next, model, xRange, yRange, secondaryYRange, hoverX,
                tool, onExportPDF, onStats, selection, onSelectionChange);
    }

    /// Returns a copy binding a shared X range signal.
    public CartesianChart xRange(Signal<@Nullable AxisRange> sharedXRange) {
        return new CartesianChart(modifiers, model, Objects.requireNonNull(sharedXRange),
                yRange, secondaryYRange, hoverX, tool, onExportPDF, onStats, selection, onSelectionChange);
    }

    /// Returns a copy binding a shared primary Y range signal.
    public CartesianChart yRange(Signal<@Nullable AxisRange> sharedYRange) {
        return new CartesianChart(modifiers, model, xRange, Objects.requireNonNull(sharedYRange),
                secondaryYRange, hoverX, tool, onExportPDF, onStats, selection, onSelectionChange);
    }

    /// Returns a copy binding a shared secondary Y range signal.
    public CartesianChart secondaryYRange(Signal<@Nullable AxisRange> sharedY2Range) {
        return new CartesianChart(modifiers, model, xRange, yRange, Objects.requireNonNull(sharedY2Range),
                hoverX, tool, onExportPDF, onStats, selection, onSelectionChange);
    }

    /// Returns a copy binding a shared crosshair hover X coordinate signal.
    public CartesianChart hoverX(Signal<@Nullable Double> sharedHoverX) {
        return new CartesianChart(modifiers, model, xRange, yRange, secondaryYRange,
                Objects.requireNonNull(sharedHoverX), tool, onExportPDF, onStats, selection, onSelectionChange);
    }

    /// Returns a copy setting the initial interactive drag tool.
    public CartesianChart tool(ChartTool initialTool) {
        return new CartesianChart(modifiers, model, xRange, yRange, secondaryYRange, hoverX,
                Objects.requireNonNull(initialTool), onExportPDF, onStats, selection, onSelectionChange);
    }

    /// Returns a copy configuring the ModeBar PDF export action.
    public CartesianChart onExportPDF(@Nullable Consumer<Scene> exporter) {
        return new CartesianChart(modifiers, model, xRange, yRange, secondaryYRange, hoverX,
                tool, exporter, onStats, selection, onSelectionChange);
    }

    /// Returns a copy observing per-frame render statistics.
    public CartesianChart onStats(@Nullable Consumer<ChartRenderStats> listener) {
        return new CartesianChart(modifiers, model, xRange, yRange, secondaryYRange, hoverX,
                tool, onExportPDF, listener, selection, onSelectionChange);
    }

    /// Returns a copy binding a shared selection signal.
    public CartesianChart selection(Signal<@Nullable ChartSelection> sharedSelection) {
        return new CartesianChart(modifiers, model, xRange, yRange, secondaryYRange, hoverX,
                tool, onExportPDF, onStats, Objects.requireNonNull(sharedSelection), onSelectionChange);
    }

    /// Returns a copy registering a selection change listener.
    public CartesianChart onSelectionChange(@Nullable Consumer<@Nullable ChartSelection> listener) {
        return new CartesianChart(modifiers, model, xRange, yRange, secondaryYRange, hoverX,
                tool, onExportPDF, onStats, selection, listener);
    }

    @Override
    protected Widget createWidget() {
        var chart = CartesianChartWidget.controlled(model);
        if (xRange != null) chart.xRange(xRange);
        if (yRange != null) chart.yRange(yRange);
        if (secondaryYRange != null) chart.secondaryYRange(secondaryYRange);
        if (hoverX != null) chart.hoverX(hoverX);
        if (tool != null) chart.tool(tool);
        if (onExportPDF != null) chart.onExportPDF(onExportPDF);
        if (onStats != null) chart.onStats(onStats);
        if (selection != null) chart.selection(selection);
        if (onSelectionChange != null) chart.onSelectionChange(onSelectionChange);
        return chart;
    }
}
