package org.glavo.oruto.core.control;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Canvas;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Stateless or per-control presentation. Bounds are in local logical units.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ControlSkin<C extends Control<?, ?>> {
    /// Measures one control using its final limits.
    LayoutMetrics measure(C control, LayoutContext cx, BoxConstraints constraints);

    /// Records the visual state for the current frame.
    void paint(C control, Canvas canvas, Rect bounds, float scale);

    /// Additional local drawings in paint order. Binding coordinates use the supplied parent-space bounds.
    default @Unmodifiable List<CompositionSubLayer> compositionSubLayers(C control, Rect bounds, float scale,
                                                                      long nowNanos) {
        return List.of();
    }

    /// Lists parts in document and paint order, from back to front.
    default @Unmodifiable List<SubPart> subParts(C control, Rect bounds) {
        return List.of();
    }

    /// Reports a preferred logical extent without running layout.
    default float intrinsic(C control, IntrinsicKind kind, float crossExtent) {
        return 0;
    }
}
