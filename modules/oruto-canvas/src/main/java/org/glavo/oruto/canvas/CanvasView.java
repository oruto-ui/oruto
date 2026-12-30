package org.glavo.oruto.canvas;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link CanvasViewWidget}.
@NotNullByDefault
public final class CanvasView extends AbstractWidgetSpec<CanvasView> {
    /// Observed retained canvas scene.
    private final CanvasScene scene;
    /// Optional grid spacing in scene units.
    private final float gridSpacing;
    /// Whether dragged items snap to grid spacing.
    private final boolean snapToGrid;

    /// Full immutable constructor.
    private CanvasView(WidgetModifiers modifiers, CanvasScene scene, float gridSpacing, boolean snapToGrid) {
        super(modifiers);
        this.scene = Objects.requireNonNull(scene, "scene");
        this.gridSpacing = gridSpacing;
        this.snapToGrid = snapToGrid;
    }

    /// Creates a declarative canvas viewport over {@code scene}.
    public static CanvasView of(CanvasScene scene) {
        return new CanvasView(WidgetModifiers.EMPTY, scene, 0f, false);
    }

    @Override
    protected CanvasView withModifiers(WidgetModifiers next) {
        return new CanvasView(next, scene, gridSpacing, snapToGrid);
    }

    /// Returns a copy configuring background grid spacing (`0` disables grid).
    public CanvasView gridSpacing(float spacing) {
        return new CanvasView(modifiers, scene, spacing, snapToGrid);
    }

    /// Returns a copy toggling grid snapping during drag operations.
    public CanvasView snapToGrid(boolean enabled) {
        return new CanvasView(modifiers, scene, gridSpacing, enabled);
    }

    @Override
    protected Widget createWidget() {
        var view = new CanvasViewWidget(scene);
        if (gridSpacing > 0f) view.gridSpacing(gridSpacing);
        if (snapToGrid) view.snapToGrid(true);
        return view;
    }
}
