package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Common activation model for labeled controls and exclusive option groups.
@NotNullByDefault
abstract class FormControl<C extends FormControl<C>> extends ThemedControl<C> {
    /// Binds the press behavior to a replaceable skin.
    FormControl(ControlSkin<C> skin) {
        this(new Press<>(), skin);
    }

    /// Binds a custom interaction behavior to a replaceable skin.
    FormControl(ControlBehavior<C> behavior, ControlSkin<C> skin) {
        super(behavior, skin);
        onNavigation(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() != org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM
                    || isEffectivelyDisabled()) return;
            boolean down = cx.event().isPressedOrRepeat();
            @Nullable PartId part = cx.targetPartId();
            if (part != null) setPartPseudoState(part, PseudoState.PRESSED, down);
            else setPseudoState(PseudoState.PRESSED, down);
        });
    }

    /// Applies a validated action to a specific part or the entire control.
    abstract void activate(@Nullable PartId part);

    /// Allows composite controls to consume arrow navigation.
    boolean navigate(PhysicalKey key, @Nullable PartId part) {
        return false;
    }

    /// Whether this control is currently laid out along the vertical inline axis.
    final boolean vertical() {
        return isVerticalWriting();
    }

    /// Shapes a label with the inherited font chain and density-specific type scale.
    final @Nullable TextLayoutResult labelLayout(String text, ControlSize size) {
        return shapeText(text, theme().fontSize(size));
    }

    /// Converts label and accessory extents to physical layout axes.
    final LayoutMetrics preferred(BoxConstraints limits, float inline, float block) {
        var size = limits.constrain(vertical() ? new Size(block, inline) : new Size(inline, block));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Positions an inline accessory relative to the start of a local box, respecting RTL horizontal layout.
    final Rect slot(Rect box, float start, float length, float thickness) {
        if (vertical()) return new Rect(box.centerX() - thickness / 2, box.y() + start, thickness, length);
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == org.glavo.oruto.text.TextDirection.RTL;
        float x = rtl ? box.maxX() - start - length : box.x() + start;
        return new Rect(x, box.centerY() - thickness / 2, length, thickness);
    }

    /// Inline length of the box.
    final float length(Rect box) {
        return vertical() ? box.height() : box.width();
    }

    /// Inline length of a shaped label.
    final float advance(@Nullable TextLayoutResult label) {
        if (label == null) return 0;
        return vertical() ? label.extent().height() : label.extent().width();
    }

    /// Centers text on the block axis and respects RTL horizontal direction.
    final void text(Canvas canvas, Rect box, float start, @Nullable TextLayoutResult label, Color ink) {
        if (label == null) return;
        var extent = label.extent();
        if (vertical()) {
            canvas.drawGlyphRuns(label.glyphRuns(), box.centerX() - extent.width() / 2, box.y() + start, Brush.solid(ink));
            return;
        }
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == org.glavo.oruto.text.TextDirection.RTL;
        float x = rtl ? box.maxX() - start - extent.width() : box.x() + start;
        canvas.drawGlyphRuns(label.glyphRuns(), x, box.centerY() - extent.height() / 2, Brush.solid(ink));
    }

    /// Tests one of the control's own transient states.
    final boolean state(PseudoState state) {
        return hasPseudoState(state);
    }

    /// Reset the captured press when a description is remounted.
    @Override protected void onUnmount() {
        super.onUnmount();
        if (behavior() instanceof Press<?> press) press.armed = false;
    }

    /// Checks whether the pointer sample lies over the armed control or subpart.
    static boolean isOverTarget(HitTestSnapshot hits, PointerEvent event, Widget c, @Nullable PartId part) {
        int i = hits.entries().size();
        var pose = c.runtime().visualPose();
        while ((i = hits.hitIndex(event.x(), event.y(), event.kind(), i, pose)) >= 0) {
            var hit = hits.entries().get(i);
            if (hit.widget() == c && hit.partId() == part) return !hit.disabled();
            if (hit.policy() != HitTestPolicy.TRANSLUCENT) return false;
        }
        return false;
    }

    /// Captures a single press and activates only on release over the same live part.
    @NotNullByDefault
    private static final class Press<C extends FormControl<C>> implements ControlBehavior<C> {
        /// Shared immutable default Space/Enter activation table for form controls.
        private static final InputMap<FormControl<?>> DEFAULT_INPUT_MAP = buildDefaultInputMap();

        /// Builds the shared activation bindings.
        private static InputMap<FormControl<?>> buildDefaultInputMap() {
            var b = InputMap.<FormControl<?>>builder();
            for (var key : new PhysicalKey[]{PhysicalKey.SPACE, PhysicalKey.ENTER}) {
                b.bind(KeyPattern.down(key, ModifierSpec.NONE), (c, cx) -> {
                    c.activate(cx.targetPartId());
                    cx.preventDefault();
                });
                b.bind(KeyPattern.of(key, KeyAction.REPEAT, ModifierSpec.NONE), (c, cx) -> cx.preventDefault());
            }
            return b.build();
        }

        /// Exposes the shared Space/Enter activation bindings so callers can remap them via {@link InputMap}.
        @Override
        @SuppressWarnings("unchecked")
        public InputMap<C> defaultInputMap() {
            return (InputMap<C>) (InputMap<?>) DEFAULT_INPUT_MAP;
        }

        /// A press is in progress.
        private boolean armed;
        /// Captured pointer.
        private int pointer;

        /// Handles cancellation on removal, drag-outside feedback, and release over the same live part.
        @Override public void pointer(C c, RoutedEventContext<PointerEvent> cx) {
            var event = cx.event();
            if (event.button() > 1 && (event.action() == PointerAction.DOWN || event.action() == PointerAction.UP)) {
                return;
            }
            @Nullable var part = cx.targetPartId();
            if (event.action() == PointerAction.DOWN && !armed) {
                if (part != null && c.isPartDisabled(part)) return;
                c.runtime().focusManager().requestFocus(new FocusTarget(c, part), false);
                pointer = event.pointerId();
                c.runtime().inputDispatcher().setPointerCapture(pointer, c, part, PointerCaptureMode.INTERRUPTIBLE);
                armed = true;
                if (part == null) c.setPseudoState(PseudoState.PRESSED, true);
                else c.setPartPseudoState(part, PseudoState.PRESSED, true);
            } else if (armed && pointer == event.pointerId() && event.action() == PointerAction.MOVE) {
                var hits = c.runtime().lastHitTestSnapshot();
                boolean inside = hits != null && isOverTarget(hits, event, c, part);
                if (part == null) c.setPseudoState(PseudoState.PRESSED, inside);
                else c.setPartPseudoState(part, PseudoState.PRESSED, inside);
            } else if (armed && pointer == event.pointerId()
                    && (event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL)) {
                armed = false;
                c.runtime().inputDispatcher().releasePointerCapture(pointer);
                if (part == null) c.setPseudoState(PseudoState.PRESSED, false);
                else c.setPartPseudoState(part, PseudoState.PRESSED, false);
                if (event.action() == PointerAction.CANCEL) return;
                var hits = Objects.requireNonNull(c.runtime().lastHitTestSnapshot());
                if (isOverTarget(hits, event, c, part)) c.activate(part);
            }
        }

        /// Leaves unclaimed keys and modified activation keys to default navigation.
        @Override public void key(C c, RoutedEventContext<KeyEvent> cx) {
            var event = cx.event();
            if (event.action() == KeyAction.UP) return;
            var key = event.physicalKey();
            if (key == PhysicalKey.SPACE || key == PhysicalKey.ENTER) {
                if ((event.modifiersMask() & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META | KeyEvent.SHIFT)) != 0) {
                    return;
                }
                if (event.action() == KeyAction.DOWN) c.activate(cx.targetPartId());
            } else if (!c.navigate(key, cx.targetPartId())) return;
            cx.preventDefault();
        }

        /// Uses the same activation path for assistive technologies.
        @Override public boolean perform(C c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || (part != null && c.isPartDisabled(part))) return false;
            c.activate(part);
            return true;
        }
    }
}
