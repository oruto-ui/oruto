package org.glavo.oruto.canvas;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link CanvasMinimapWidget}.
@NotNullByDefault
public final class CanvasMinimap extends AbstractWidgetSpec<CanvasMinimap> {
    /// Optional direct retained target view.
    private final @Nullable CanvasViewWidget target;
    /// Optional decoupled canvas controller target.
    private final @Nullable CanvasController controller;

    /// Full immutable constructor.
    private CanvasMinimap(WidgetModifiers modifiers, @Nullable CanvasViewWidget target,
                          @Nullable CanvasController controller) {
        super(modifiers);
        this.target = target;
        this.controller = controller;
    }

    /// Creates a declarative overview minimap linked to {@code controller}.
    public static CanvasMinimap of(CanvasController controller) {
        return new CanvasMinimap(WidgetModifiers.EMPTY, null, Objects.requireNonNull(controller, "controller"));
    }

    /// Creates a declarative overview minimap linked directly to {@code target}.
    public static CanvasMinimap of(CanvasViewWidget target) {
        return new CanvasMinimap(WidgetModifiers.EMPTY, Objects.requireNonNull(target, "target"), null);
    }

    @Override
    protected CanvasMinimap withModifiers(WidgetModifiers next) {
        return new CanvasMinimap(next, target, controller);
    }

    @Override
    protected Widget createWidget() {
        return controller != null
                ? new CanvasMinimapWidget(controller)
                : new CanvasMinimapWidget(Objects.requireNonNull(target));
    }
}
