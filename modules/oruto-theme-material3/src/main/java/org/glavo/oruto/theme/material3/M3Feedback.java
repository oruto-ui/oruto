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
import org.glavo.oruto.core.animation.SpringDriver;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Per-control feedback with independent state transitions for each interactive part.
@NotNullByDefault
final class M3Feedback {
    /// Ink shared by mutually exclusive press targets.
    private final M3Ripple ripple = new M3Ripple();
    /// Part that received the last press, retained through release.
    private @Nullable PartId origin;
    /// Springs keyed by visual property or part identity.
    private final Map<Object, SpringDriver> values = new HashMap<>();

    /// Returns the transition for one independent visual property.
    SpringDriver spring(Object key) {
        return values.computeIfAbsent(key, _ -> Material3MotionScheme.springDriver());
    }

    /// Releases every registration on replacement.
    void detach() {
        ripple.detach();
        values.values().forEach(SpringDriver::detach);
        values.clear();
        origin = null;
    }

    /// Routes a contact without consuming input.
    void pointer(Widget widget, RoutedEventContext<PointerEvent> cx) {
        if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) origin = cx.targetPartId();
        ripple.handlePointer(widget, cx);
    }

    /// Morphs the resting radius on expressive presses using the default medium corner target.
    float radius(Control<?, ?> c, float resting, boolean pressed) {
        var tokens = M3Drawing.tokens(c);
        return radius(c, resting, Math.min(resting, tokens.shapes().medium()), pressed);
    }

    /// Morphs the resting radius toward an explicit pressed corner target on expressive presses.
    float radius(Control<?, ?> c, float resting, float pressedTarget, boolean pressed) {
        var tokens = M3Drawing.tokens(c);
        float target = tokens.motion().expressive() && pressed ? pressedTarget : resting;
        return spring("radius").animateTo(c, target, tokens.motion().fastSpatial());
    }

    /// Paints a fading single-layer state overlay and the splash clipped to its pressed part.
    void paint(Control<?, ?> c, Canvas canvas, Rect bounds, RoundedRect shape, Color ink,
               boolean hover, boolean focus, boolean pressed, @Nullable PartId part) {
        paintLayer(c, canvas, bounds, shape, ink, ink, hover, focus, pressed, false, part);
    }

    /// Paints a fading single-layer state overlay with optional drag state and splash.
    void paint(Control<?, ?> c, Canvas canvas, Rect bounds, RoundedRect shape, Color ink,
               boolean hover, boolean focus, boolean pressed, boolean dragged, @Nullable PartId part) {
        paintLayer(c, canvas, bounds, shape, ink, ink, hover, focus, pressed, dragged, part);
    }

    /// Paints a fading single-layer state overlay with distinct rest and press splash inks.
    void paint(Control<?, ?> c, Canvas canvas, Rect bounds, RoundedRect shape, Color ink, Color pressInk,
               boolean hover, boolean focus, boolean pressed, boolean dragged, @Nullable PartId part) {
        paintLayer(c, canvas, bounds, shape, ink, pressInk, hover, focus, pressed, dragged, part);
    }

    /// Keeps the state layer and splash centered on a selection control's indicator.
    void halo(Control<?, ?> c, Canvas canvas, Rect area, Color ink,
              boolean hover, boolean focus, boolean pressed, @Nullable PartId part) {
        paintLayer(c, canvas, null, rounded(area, area.width() / 2f), ink, ink, hover, focus, pressed, false, part);
    }

    /// Keeps the state layer and splash centered on a selection control's indicator with distinct press ink.
    void halo(Control<?, ?> c, Canvas canvas, Rect area, Color ink, Color pressInk,
              boolean hover, boolean focus, boolean pressed, @Nullable PartId part) {
        paintLayer(c, canvas, null, rounded(area, area.width() / 2f), ink, pressInk, hover, focus, pressed, false, part);
    }

    /// A null pointer area anchors the splash at the shape center.
    /// Enforces the MD3 single-layer rule by cross-fading the base layer against any visible splash.
    private void paintLayer(Control<?, ?> c, Canvas canvas, @Nullable Rect bounds, RoundedRect shape,
                            Color ink, Color pressInk, boolean hover, boolean focus, boolean pressed,
                            boolean dragged, @Nullable PartId part) {
        boolean splashVisible = (part == null || part == origin) && ripple.isVisible();
        boolean splashActive = splashVisible && ripple.isPressed();
        float target = splashActive ? 0f
                : M3StateLayer.alpha(hover, focus, pressed && !splashVisible, dragged);
        float alpha = spring(part == null ? "state" : part).animateTo(c,
                target, M3Drawing.tokens(c).motion().fastEffects());
        if (splashVisible) {
            alpha *= 1f - ripple.fadeAlpha();
        }
        if (alpha > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(ink, alpha)));
        }
        if (splashVisible) {
            if (bounds == null) ripple.paintCentered(canvas, shape, pressInk);
            else ripple.paint(canvas, bounds, shape, pressInk);
        }
    }
}
