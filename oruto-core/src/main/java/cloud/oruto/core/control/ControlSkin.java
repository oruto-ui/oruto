package cloud.oruto.core.control;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.IntrinsicKind;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.scene.Canvas;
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

    /// Lists parts in document and paint order, from back to front.
    default @Unmodifiable List<SubPart> subParts(C control, Rect bounds) {
        return List.of();
    }

    /// Reports a preferred logical extent without running layout.
    default float intrinsic(C control, IntrinsicKind kind, float crossExtent) {
        return 0;
    }
}
