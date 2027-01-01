package org.glavo.oruto.theme.material3;

import java.util.HashMap;
import java.util.Map;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Per-control feedback backed by {@link MutableInteractionSource} and {@link M3Indication},
/// plus expressive corner-radius and auxiliary property springs.
@NotNullByDefault
final class M3Feedback {
    /// Interaction source translating skin pointer callbacks into paired press events.
    private final MutableInteractionSource source = MutableInteractionSource.create();
    /// Active Material 3 indication presenter attached lazily for the current owner widget.
    private @Nullable M3Indication.Instance indication;
    /// Owner widget currently bound to {@link #indication}.
    private @Nullable Widget owner;
    /// Open pointer presses keyed by pointer id so overlapping contacts remain balanced.
    private final Map<Integer, PressInteraction.Press> activePresses = new HashMap<>(2);
    /// Springs keyed by auxiliary visual properties (radius, lift, check, stroke, bubble).
    private final Map<Object, SpringDriver> values = new HashMap<>();

    /// Returns the transition for one independent auxiliary visual property.
    SpringDriver spring(Object key) {
        return values.computeIfAbsent(key, _ -> Material3MotionScheme.springDriver());
    }

    /// Lazily attaches or rebinds the shared {@link M3Indication.Instance} to {@code widget}.
    private M3Indication.Instance ensureIndication(Widget widget) {
        if (owner != widget || indication == null) {
            if (indication != null) indication.detach();
            owner = widget;
            indication = M3Indication.INSTANCE.attach(widget, source);
        }
        return indication;
    }

    /// Releases every registration on replacement.
    void detach() {
        source.reset();
        activePresses.clear();
        if (indication != null) {
            indication.detach();
            indication = null;
        }
        owner = null;
        values.values().forEach(SpringDriver::detach);
        values.clear();
    }

    /// Routes a contact into {@link #source} without consuming input.
    void pointer(Widget widget, RoutedEventContext<PointerEvent> cx) {
        ensureIndication(widget);
        var event = cx.event();
        switch (event.action()) {
            case DOWN -> {
                if (event.button() <= 1) {
                    @Nullable var previous = activePresses.remove(event.pointerId());
                    if (previous != null) source.emit(new PressInteraction.Cancel(previous));
                    var press = new PressInteraction.Press(cx.localX(), cx.localY(), cx.targetPartId(), false);
                    activePresses.put(event.pointerId(), press);
                    source.emit(press);
                }
            }
            case UP -> {
                @Nullable var press = activePresses.remove(event.pointerId());
                if (press != null) source.emit(new PressInteraction.Release(press));
            }
            case CANCEL -> {
                @Nullable var press = activePresses.remove(event.pointerId());
                if (press != null) source.emit(new PressInteraction.Cancel(press));
            }
            case LEAVE -> {
                if (widget.runtime().inputDispatcher().capturedTarget(event.pointerId()) == null) {
                    @Nullable var press = activePresses.remove(event.pointerId());
                    if (press != null) source.emit(new PressInteraction.Release(press));
                }
            }
            default -> {}
        }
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

    /// Delegates single-layer cross-fade and splash drawing to {@link M3Indication}.
    private void paintLayer(Control<?, ?> c, Canvas canvas, @Nullable Rect bounds, RoundedRect shape,
                            Color ink, Color pressInk, boolean hover, boolean focus, boolean pressed,
                            boolean dragged, @Nullable PartId part) {
        ensureIndication(c).paintLayer(canvas, bounds, shape, ink, pressInk,
                hover, focus, pressed, dragged, part, M3Drawing.tokens(c));
    }
}
