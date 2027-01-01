package org.glavo.oruto.theme.material3.component;

import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.spec.WidgetDirective;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Per-widget activation and ripple feedback for Material 3 surfaces.
@NotNullByDefault
final class M3Interactions implements WidgetDirective {
    /// Keyboard activations pass true so menus can manage focus.
    private @Nullable Consumer<Boolean> activate;
    /// Hover includes the owner's descendants.
    private final BooleanSignal hovered = Signal.ofBoolean(false);
    /// A pending primary press can be cancelled by leaving the target.
    private final BooleanSignal pressed = Signal.ofBoolean(false);
    /// Bounded ripple shared with the owner's painter.
    final M3Ripple ripple = new M3Ripple();
    /// Opacity of the hover and focus state layer.
    final SpringDriver stateAlpha = Material3MotionScheme.springDriver();
    /// Owning widget captured during {@link #attach(Widget)} for semantic action updates.
    private @Nullable Widget owner;

    /// Creates a passive surface until a click handler is set.
    M3Interactions() {}

    /// Creates a directive for a simple click handler.
    static M3Interactions rippleActivate(@Nullable Runnable action) {
        var interactions = new M3Interactions();
        interactions.onClick(action);
        return interactions;
    }

    /// Creates a directive distinguishing keyboard from pointer activation.
    static M3Interactions rippleActivate(Consumer<Boolean> action) {
        var interactions = new M3Interactions();
        interactions.activate = action;
        return interactions;
    }

    /// Replaces or clears the click action of an optional interactive surface.
    void onClick(@Nullable Runnable action) {
        activate = action == null ? null : _ -> action.run();
        syncSemanticAction();
    }

    /// Synchronizes {@link SemanticAction#CLICK} on the attached widget when interactive state changes.
    private void syncSemanticAction() {
        @Nullable Widget widget = owner;
        if (widget == null) return;
        if (activate != null) {
            widget.onSemanticAction(SemanticAction.CLICK, (_, _) -> {
                @Nullable var action = activate;
                if (action == null || M3Typography.isEffectivelyDisabled(widget)) return false;
                action.accept(true);
                return true;
            });
        } else {
            widget.clearSemanticAction(SemanticAction.CLICK);
        }
    }

    /// Whether this surface currently accepts activation.
    boolean interactive() {
        return activate != null;
    }

    /// Returns the hover state without subscribing.
    boolean hovered() {
        return hovered.peek();
    }

    /// Returns the press state without subscribing.
    boolean pressed() {
        return pressed.peek();
    }

    /// Tracks hover and press for reactive content colors.
    boolean engaged() {
        return hovered.get() || pressed.get();
    }

    /// Updates hover feedback across nested content.
    void hover(Widget owner, boolean inside) {
        boolean next = inside && interactive() && !M3Typography.isEffectivelyDisabled(owner);
        if (hovered.peek() != next) {
            hovered.set(next);
            owner.markDirty(DirtyDomain.PAINT);
        }
    }

    /// Handles primary pointer presses, keyboard activation, semantics, and slot recycling on the original widget.
    @Override public void attach(Widget widget) {
        this.owner = widget;
        syncSemanticAction();
        widget.onSlotRecycle(() -> {
            hovered.set(false);
            pressed.set(false);
            ripple.cancel();
        });
        widget.onPointer(EventPhase.AT_TARGET, cx -> {
            var event = cx.event();
            @Nullable var action = activate;
            switch (event.action()) {
                case ENTER -> hover(widget, true);
                case LEAVE, CANCEL -> {
                    if (event.action() == PointerAction.LEAVE) hover(widget, false);
                    pressed.set(false);
                    ripple.cancel();
                }
                case DOWN -> {
                    if (action == null || event.button() > 1 || M3Typography.isEffectivelyDisabled(widget)) return;
                    pressed.set(true);
                    ripple.trigger(widget, cx.localX(), cx.localY());
                    cx.stopPropagation();
                }
                case UP -> {
                    if (!pressed.peek() || event.button() > 1) return;
                    pressed.set(false);
                    if (action == null || M3Typography.isEffectivelyDisabled(widget)) {
                        ripple.cancel();
                        return;
                    }
                    ripple.release();
                    action.accept(false);
                    cx.stopPropagation();
                }
                default -> {}
            }
        });
        widget.onKey(EventPhase.AT_TARGET, cx -> {
            @Nullable var action = activate;
            if (action == null || M3Typography.isEffectivelyDisabled(widget)) return;
            var event = cx.event();
            if (event.action() == KeyAction.DOWN
                    && (event.physicalKey() == PhysicalKey.ENTER || event.physicalKey() == PhysicalKey.SPACE)) {
                cx.preventDefault();
                action.accept(true);
            }
        });
    }

    /// Paints a state layer cross-faded with the ripple.
    void paint(Widget owner, Canvas canvas, Rect bounds, RoundedRect shape, Color ink, Material3Tokens tokens) {
        boolean focused = (owner.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
        M3FabWidget.paintStateAndRipple(owner, canvas, bounds, shape, ink,
                hovered(), focused, pressed(), stateAlpha, ripple, tokens);
    }
}
