package org.glavo.oruto.charts.scene3d;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene3d.OrbitCameraController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link Chart3DWidget}.
@NotNullByDefault
public final class Chart3D extends AbstractWidgetSpec<Chart3D> {
    /// Reactive 3D plot model source.
    private final ReadableSignal<Plot3DModel> model;
    /// Optional orbit camera controller.
    private final @Nullable OrbitCameraController camera;
    /// Optional hardware GPU preference flag.
    private final @Nullable Boolean preferHardwareGPU;
    /// Optional hover info callback.
    private final @Nullable Consumer<@Nullable Hover3DInfo> onHover;
    /// Optional PDF export callback.
    private final @Nullable Consumer<Scene> onExportPDF;

    /// Full immutable constructor.
    private Chart3D(
            WidgetModifiers modifiers,
            ReadableSignal<Plot3DModel> model,
            @Nullable OrbitCameraController camera,
            @Nullable Boolean preferHardwareGPU,
            @Nullable Consumer<@Nullable Hover3DInfo> onHover,
            @Nullable Consumer<Scene> onExportPDF
    ) {
        super(modifiers);
        this.model = Objects.requireNonNull(model, "model");
        this.camera = camera;
        this.preferHardwareGPU = preferHardwareGPU;
        this.onHover = onHover;
        this.onExportPDF = onExportPDF;
    }

    /// Creates a declarative 3D chart from a static {@link Plot3DModel}.
    public static Chart3D of(Plot3DModel model) {
        return controlled(Signal.of(Objects.requireNonNull(model, "model")));
    }

    /// Creates a declarative 3D chart driven by a reactive {@link Plot3DModel} signal.
    public static Chart3D controlled(ReadableSignal<Plot3DModel> model) {
        return new Chart3D(WidgetModifiers.EMPTY, model, null, null, null, null);
    }

    @Override
    protected Chart3D withModifiers(WidgetModifiers next) {
        return new Chart3D(next, model, camera, preferHardwareGPU, onHover, onExportPDF);
    }

    /// Returns a copy attaching an external {@link OrbitCameraController}.
    public Chart3D camera(OrbitCameraController controller) {
        return new Chart3D(modifiers, model, Objects.requireNonNull(controller, "controller"),
                preferHardwareGPU, onHover, onExportPDF);
    }

    /// Returns a copy preferring hardware GPU rendering when available.
    public Chart3D preferHardwareGPU(boolean enabled) {
        return new Chart3D(modifiers, model, camera, enabled, onHover, onExportPDF);
    }

    /// Returns a copy registering a 3D hover info listener.
    public Chart3D onHover(@Nullable Consumer<@Nullable Hover3DInfo> listener) {
        return new Chart3D(modifiers, model, camera, preferHardwareGPU, listener, onExportPDF);
    }

    /// Returns a copy configuring the ModeBar PDF export action.
    public Chart3D onExportPDF(@Nullable Consumer<Scene> exporter) {
        return new Chart3D(modifiers, model, camera, preferHardwareGPU, onHover, exporter);
    }

    @Override
    protected Widget createWidget() {
        var chart = Chart3DWidget.controlled(model);
        if (camera != null) chart.camera(camera);
        if (preferHardwareGPU != null) chart.preferHardwareGPU(preferHardwareGPU);
        if (onHover != null) chart.onHover(onHover);
        if (onExportPDF != null) chart.onExportPDF(onExportPDF);
        return chart;
    }
}
