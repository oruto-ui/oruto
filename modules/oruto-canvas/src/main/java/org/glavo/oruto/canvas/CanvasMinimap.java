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
    /// Decoupled canvas controller target.
    private final CanvasController controller;

    /// Full immutable constructor.
    private CanvasMinimap(WidgetModifiers modifiers, CanvasController controller) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    /// Creates a declarative overview minimap linked to {@code controller}.
    public static CanvasMinimap of(CanvasController controller) {
        return new CanvasMinimap(WidgetModifiers.EMPTY, controller);
    }

    @Override
    protected CanvasMinimap withModifiers(WidgetModifiers next) {
        return new CanvasMinimap(next, controller);
    }

    @Override
    protected Widget createWidget() {
        return new CanvasMinimapWidget(controller);
    }
}
