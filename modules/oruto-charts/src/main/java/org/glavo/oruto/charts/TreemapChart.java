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

/// Immutable declarative description for {@link TreemapChartWidget}.
@NotNullByDefault
public final class TreemapChart extends AbstractWidgetSpec<TreemapChart> {
    /// Reactive treemap model source.
    private final ReadableSignal<TreemapModel> model;
    /// Optional node selection listener.
    private final @Nullable Consumer<TreemapNode> onNodeSelect;
    /// Optional PDF export callback.
    private final @Nullable Consumer<Scene> onExportPDF;

    /// Full immutable constructor.
    private TreemapChart(
            WidgetModifiers modifiers,
            ReadableSignal<TreemapModel> model,
            @Nullable Consumer<TreemapNode> onNodeSelect,
            @Nullable Consumer<Scene> onExportPDF
    ) {
        super(modifiers);
        this.model = Objects.requireNonNull(model, "model");
        this.onNodeSelect = onNodeSelect;
        this.onExportPDF = onExportPDF;
    }

    /// Creates a declarative treemap chart from a static {@link TreemapModel}.
    public static TreemapChart of(TreemapModel model) {
        return controlled(Signal.of(Objects.requireNonNull(model, "model")));
    }

    /// Creates a declarative treemap chart driven by a reactive {@link TreemapModel} signal.
    public static TreemapChart controlled(ReadableSignal<TreemapModel> model) {
        return new TreemapChart(WidgetModifiers.EMPTY, model, null, null);
    }

    @Override
    protected TreemapChart withModifiers(WidgetModifiers next) {
        return new TreemapChart(next, model, onNodeSelect, onExportPDF);
    }

    /// Returns a copy registering a node selection listener.
    public TreemapChart onNodeSelect(@Nullable Consumer<TreemapNode> listener) {
        return new TreemapChart(modifiers, model, listener, onExportPDF);
    }

    /// Returns a copy configuring the ModeBar PDF export action.
    public TreemapChart onExportPDF(@Nullable Consumer<Scene> exporter) {
        return new TreemapChart(modifiers, model, onNodeSelect, exporter);
    }

    @Override
    protected Widget createWidget() {
        var chart = TreemapChartWidget.controlled(model);
        if (onNodeSelect != null) chart.onNodeSelect(onNodeSelect);
        if (onExportPDF != null) chart.onExportPDF(onExportPDF);
        return chart;
    }
}
