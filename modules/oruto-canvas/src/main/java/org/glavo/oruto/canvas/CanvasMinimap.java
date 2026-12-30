package org.glavo.oruto.canvas;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link CanvasMinimapWidget}.
@NotNullByDefault
public final class CanvasMinimap extends AbstractWidgetSpec<CanvasMinimap> {
    /// Target main view whose camera this minimap mirrors.
    private final CanvasViewWidget target;

    /// Full immutable constructor.
    private CanvasMinimap(WidgetModifiers modifiers, CanvasViewWidget target) {
        super(modifiers);
        this.target = Objects.requireNonNull(target, "target");
    }

    /// Creates a declarative overview minimap linked to {@code target}.
    public static CanvasMinimap of(CanvasViewWidget target) {
        return new CanvasMinimap(WidgetModifiers.EMPTY, target);
    }

    @Override
    protected CanvasMinimap withModifiers(WidgetModifiers next) {
        return new CanvasMinimap(next, target);
    }

    @Override
    protected Widget createWidget() {
        return new CanvasMinimapWidget(target);
    }
}
