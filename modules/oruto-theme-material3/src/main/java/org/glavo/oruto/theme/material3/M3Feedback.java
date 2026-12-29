package org.glavo.oruto.theme.material3;

import java.util.HashMap;
import java.util.Map;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.internal.M3SpringValue;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Per-control feedback with independent state transitions for each interactive part.
@NotNullByDefault
final class M3Feedback {
    /// Ink shared by mutually exclusive press targets.
    private final M3Ripple ripple = new M3Ripple();
    /// Part that received the last press, retained through release.
    private @Nullable PartId origin;
    /// Springs keyed by visual property or part identity.
    private final Map<Object, M3SpringValue> values = new HashMap<>();

    /// Returns the transition for one independent visual property.
    M3SpringValue spring(Object key) {
        return values.computeIfAbsent(key, ignored -> new M3SpringValue());
    }

    /// Releases every registration on replacement.
    void detach() {
        ripple.detach();
        values.values().forEach(M3SpringValue::detach);
        values.clear();
        origin = null;
    }

    /// Routes a contact without consuming input.
    void pointer(Widget widget, RoutedEventContext<PointerEvent> cx) {
        if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) origin = cx.targetPartId();
        ripple.handlePointer(widget, cx);
    }

    /// Morphs the resting radius on expressive presses.
    float radius(Control<?, ?> c, float resting, boolean pressed) {
        var tokens = M3Drawing.tokens(c);
        float target = tokens.motion().expressive() && pressed ? Math.min(resting, tokens.shapes().medium()) : resting;
        return spring("radius").animateTo(c, target, tokens.motion().fastSpatial());
    }

    /// Paints a fading state layer and the splash clipped to its pressed part.
    void paint(Control<?, ?> c, Canvas canvas, Rect bounds, RoundedRect shape, Color ink,
               boolean hover, boolean focus, boolean pressed, @Nullable PartId part) {
        paintLayer(c, canvas, bounds, shape, ink, hover, focus, pressed, part);
    }

    /// Keeps the state layer and splash centered on a selection control's indicator.
    void halo(Control<?, ?> c, Canvas canvas, Rect area, Color ink,
              boolean hover, boolean focus, boolean pressed, @Nullable PartId part) {
        paintLayer(c, canvas, null, M3Drawing.rounded(area, area.width() / 2f), ink, hover, focus, pressed, part);
    }

    /// A null pointer area anchors the splash at the shape center.
    private void paintLayer(Control<?, ?> c, Canvas canvas, @Nullable Rect bounds, RoundedRect shape, Color ink,
                            boolean hover, boolean focus, boolean pressed, @Nullable PartId part) {
        boolean splash = (part == null || part == origin) && ripple.isVisible();
        float alpha = spring(part == null ? "state" : part).animateTo(c,
                M3StateLayer.alpha(hover, focus, pressed && !splash, false), M3Drawing.tokens(c).motion().fastEffects());
        if (alpha > 0f) canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(ink, alpha)));
        if (splash) {
            if (bounds == null) ripple.paintCentered(canvas, shape, ink);
            else ripple.paint(canvas, bounds, shape, ink);
        }
    }
}
