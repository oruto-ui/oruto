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

/// Immutable declarative description for {@link SankeyChartWidget}.
@NotNullByDefault
public final class SankeyChart extends AbstractWidgetSpec<SankeyChart> {
    /// Reactive Sankey diagram model source.
    private final ReadableSignal<SankeyModel> model;
    /// Optional PDF export callback.
    private final @Nullable Consumer<Scene> onExportPDF;

    /// Full immutable constructor.
    private SankeyChart(
            WidgetModifiers modifiers,
            ReadableSignal<SankeyModel> model,
            @Nullable Consumer<Scene> onExportPDF
    ) {
        super(modifiers);
        this.model = Objects.requireNonNull(model, "model");
        this.onExportPDF = onExportPDF;
    }

    /// Creates a declarative Sankey chart from a static {@link SankeyModel}.
    public static SankeyChart of(SankeyModel model) {
        return controlled(Signal.of(Objects.requireNonNull(model, "model")));
    }

    /// Creates a declarative Sankey chart driven by a reactive {@link SankeyModel} signal.
    public static SankeyChart controlled(ReadableSignal<SankeyModel> model) {
        return new SankeyChart(WidgetModifiers.EMPTY, model, null);
    }

    @Override
    protected SankeyChart withModifiers(WidgetModifiers next) {
        return new SankeyChart(next, model, onExportPDF);
    }

    /// Returns a copy configuring the ModeBar PDF export action.
    public SankeyChart onExportPDF(@Nullable Consumer<Scene> exporter) {
        return new SankeyChart(modifiers, model, exporter);
    }

    @Override
    protected Widget createWidget() {
        var chart = SankeyChartWidget.controlled(model);
        if (onExportPDF != null) chart.onExportPDF(onExportPDF);
        return chart;
    }
}
