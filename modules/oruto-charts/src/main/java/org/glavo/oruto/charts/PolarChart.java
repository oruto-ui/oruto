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

/// Immutable declarative description for {@link PolarChartWidget}.
@NotNullByDefault
public final class PolarChart extends AbstractWidgetSpec<PolarChart> {
    /// Reactive polar chart model source.
    private final ReadableSignal<PolarChartModel> model;
    /// Optional PDF export callback.
    private final @Nullable Consumer<Scene> onExportPDF;

    /// Full immutable constructor.
    private PolarChart(
            WidgetModifiers modifiers,
            ReadableSignal<PolarChartModel> model,
            @Nullable Consumer<Scene> onExportPDF
    ) {
        super(modifiers);
        this.model = Objects.requireNonNull(model, "model");
        this.onExportPDF = onExportPDF;
    }

    /// Creates a declarative polar chart from a static {@link PolarChartModel}.
    public static PolarChart of(PolarChartModel model) {
        return controlled(Signal.of(Objects.requireNonNull(model, "model")));
    }

    /// Creates a declarative polar chart driven by a reactive {@link PolarChartModel} signal.
    public static PolarChart controlled(ReadableSignal<PolarChartModel> model) {
        return new PolarChart(WidgetModifiers.EMPTY, model, null);
    }

    @Override
    protected PolarChart withModifiers(WidgetModifiers next) {
        return new PolarChart(next, model, onExportPDF);
    }

    /// Returns a copy configuring the ModeBar PDF export action.
    public PolarChart onExportPDF(@Nullable Consumer<Scene> exporter) {
        return new PolarChart(modifiers, model, exporter);
    }

    @Override
    protected Widget createWidget() {
        var chart = PolarChartWidget.controlled(model);
        if (onExportPDF != null) chart.onExportPDF(onExportPDF);
        return chart;
    }
}
