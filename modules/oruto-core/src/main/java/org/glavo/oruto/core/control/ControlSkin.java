package org.glavo.oruto.core.control;

import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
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
@NotNullByDefault
public interface ControlSkin<C extends Control<?, ?>> {
    /// Called when this skin becomes active on a mounted control.
    default void install(C control) {}

    /// Releases presentation resources before replacement or unmount.
    default void uninstall(C control) {}

    /// Observes target pointer input without changing propagation or control behavior.
    default void onPointer(C control, RoutedEventContext<PointerEvent> context) {}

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
