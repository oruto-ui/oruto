package org.glavo.oruto.charts;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link PieChartWidget}.
@NotNullByDefault
public final class PieChart extends AbstractWidgetSpec<PieChart> {
    /// Reactive pie model source.
    private final ReadableSignal<PieChartModel> model;
    /// Optional slice selection listener.
    private final @Nullable Consumer<@Nullable PieSlice> onSliceSelect;
    /// Optional PDF export callback.
    private final @Nullable Consumer<Scene> onExportPDF;

    /// Full immutable constructor.
    private PieChart(
            WidgetModifiers modifiers,
            ReadableSignal<PieChartModel> model,
            @Nullable Consumer<@Nullable PieSlice> onSliceSelect,
            @Nullable Consumer<Scene> onExportPDF
    ) {
        super(modifiers);
        this.model = Objects.requireNonNull(model, "model");
        this.onSliceSelect = onSliceSelect;
        this.onExportPDF = onExportPDF;
    }

    /// Creates a declarative pie chart from a static {@link PieChartModel}.
    public static PieChart of(PieChartModel model) {
        return controlled(Signal.of(Objects.requireNonNull(model, "model")));
    }

    /// Creates a declarative pie chart driven by a reactive {@link PieChartModel} signal.
    public static PieChart controlled(ReadableSignal<PieChartModel> model) {
        return new PieChart(WidgetModifiers.EMPTY, model, null, null);
    }

    @Override
    protected PieChart withModifiers(WidgetModifiers next) {
        return new PieChart(next, model, onSliceSelect, onExportPDF);
    }

    /// Returns a copy registering a slice selection callback.
    public PieChart onSliceSelect(@Nullable Consumer<@Nullable PieSlice> listener) {
        return new PieChart(modifiers, model, listener, onExportPDF);
    }

    /// Returns a copy configuring the ModeBar PDF export action.
    public PieChart onExportPDF(@Nullable Consumer<Scene> exporter) {
        return new PieChart(modifiers, model, onSliceSelect, exporter);
    }

    @Override
    protected Widget createWidget() {
        var chart = PieChartWidget.controlled(model);
        if (onSliceSelect != null) chart.onSliceSelect(onSliceSelect);
        if (onExportPDF != null) chart.onExportPDF(onExportPDF);
        return chart;
    }
}
