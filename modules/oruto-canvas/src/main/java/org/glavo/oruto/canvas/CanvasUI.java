package org.glavo.oruto.canvas;

import java.util.Objects;
import org.glavo.oruto.core.component.ComponentSpec;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Isolated declarative static entry point for {@code oruto-canvas}.
@NotNullByDefault
public final class CanvasUI {
    /// Non-instantiable namespace.
    private CanvasUI() {}

    /// Creates a reusable {@link WidgetSpec} displaying {@code scene} in a {@link CanvasView}.
    public static WidgetSpec canvasView(CanvasScene scene) {
        Objects.requireNonNull(scene, "scene");
        return ComponentSpec.of(() -> new CanvasView(scene));
    }

    /// Creates a reusable {@link WidgetSpec} displaying a {@link CanvasMinimap} linked to {@code target}.
    public static WidgetSpec canvasMinimap(CanvasView target) {
        Objects.requireNonNull(target, "target");
        return ComponentSpec.of(() -> new CanvasMinimap(target));
    }
}
