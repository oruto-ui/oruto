package org.glavo.oruto.theme.material3.component;

import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.interaction.HoverInteraction;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.spec.WidgetDirective;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3Indication;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Per-widget activation and ripple feedback for Material 3 surfaces, built on
/// {@link WidgetDirectives#clickable}, {@link MutableInteractionSource}, and {@link M3Indication}.
@NotNullByDefault
final class M3Interactions implements WidgetDirective {
    /// Keyboard and semantic activations pass {@code true} so menus can manage focus.
    private @Nullable Consumer<Boolean> activate;
    /// Interaction source shared by the directive, {@link M3Indication}, and subtree hover tracking.
    private final MutableInteractionSource source = MutableInteractionSource.create();
    /// Attached Material 3 indication presenter for the current active lifetime.
    private @Nullable M3Indication.Instance indication;
    /// Active hover event emitted via {@link #hover(Widget, boolean)} across child descendants.
    private @Nullable HoverInteraction.Enter withinHover;
    /// Whether the most recent press observed on {@link #source} was keyboard or semantic.
    private boolean lastPressKeyboard;
    /// Owning widget captured during {@link #attach(Widget)}.
    private @Nullable Widget owner;
    /// Whether {@link WidgetDirectives#clickable} has been attached to {@link #owner}.
    private boolean directiveAttached;

    /// Creates a passive surface until a click handler is set.
    M3Interactions() {
        source.subscribe(interaction -> {
            if (interaction instanceof PressInteraction.Press press) {
                lastPressKeyboard = press.keyboard();
            } else if (interaction instanceof HoverInteraction.Exit exit && exit.enter() == withinHover) {
                withinHover = null;
            }
        });
    }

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
        syncActivation();
    }

    /// Lazily binds {@link WidgetDirectives#clickable} once an action is present, or clears semantics when removed.
    private void syncActivation() {
        @Nullable Widget widget = owner;
        if (widget == null) return;
        if (activate != null) {
            if (!directiveAttached) {
                directiveAttached = true;
                widget.use(WidgetDirectives.clickable(source, null, null, null, () -> {
                    @Nullable var action = activate;
                    if (action == null || M3Typography.isEffectivelyDisabled(widget)) return;
                    action.accept(lastPressKeyboard);
                }));
            } else {
                widget.onSemanticAction(SemanticAction.CLICK, (_, _) -> {
                    @Nullable var action = activate;
                    if (action == null || M3Typography.isEffectivelyDisabled(widget)) return false;
                    var press = new PressInteraction.Press(0f, 0f, null, true);
                    source.emit(press);
                    source.emit(new PressInteraction.Release(press));
                    action.accept(true);
                    return true;
                });
            }
        } else {
            clearWithinHover(widget);
            source.reset();
            widget.clearSemanticAction(SemanticAction.CLICK);
        }
    }

    /// Whether this surface currently accepts activation.
    boolean interactive() {
        return activate != null;
    }

    /// Returns the hover state without subscribing.
    boolean hovered() {
        return source.peekHovered();
    }

    /// Returns the press state without subscribing.
    boolean pressed() {
        return source.peekPressed();
    }

    /// Tracks hover and press reactively for content colors.
    boolean engaged() {
        return source.isHovered().get() || source.isPressed().get();
    }

    /// Updates subtree hover feedback across nested content without colliding with pointer-target hovers.
    void hover(Widget widget, boolean inside) {
        boolean next = inside && interactive() && !M3Typography.isEffectivelyDisabled(widget);
        if (next) {
            if (withinHover == null) {
                withinHover = new HoverInteraction.Enter(null);
                source.emit(withinHover);
                markPaintDirty(widget);
            }
        } else if (withinHover != null) {
            clearWithinHover(widget);
        }
    }

    /// Ends the subtree hover interaction when present.
    private void clearWithinHover(Widget widget) {
        @Nullable var prev = withinHover;
        if (prev == null) return;
        withinHover = null;
        source.emit(new HoverInteraction.Exit(prev));
        markPaintDirty(widget);
    }

    /// Attaches {@link M3Indication}, activation directive (when interactive), and lifecycle cleanup.
    @Override
    public void attach(Widget widget) {
        this.owner = widget;
        widget.whenActive(activeScope -> {
            ensureIndication(widget);
            activeScope.onDispose(() -> {
                withinHover = null;
                source.reset();
                if (indication != null) {
                    indication.detach();
                    indication = null;
                }
            });
        });
        widget.onSlotRecycle(() -> {
            withinHover = null;
            source.reset();
        });
        syncActivation();
    }

    /// Lazily binds {@link M3Indication.Instance} for the active widget.
    private M3Indication.Instance ensureIndication(Widget widget) {
        if (indication == null) {
            indication = M3Indication.INSTANCE.attach(widget, source);
        }
        return indication;
    }

    /// Paints a state layer cross-faded with the ripple using {@code ink} for both rest and press layers.
    void paint(Widget widget, Canvas canvas, Rect bounds, RoundedRect shape, Color ink, Material3Tokens tokens) {
        paint(widget, canvas, bounds, shape, ink, ink, tokens);
    }

    /// Paints a state layer cross-faded with the ripple using distinct rest and press inks.
    void paint(Widget widget, Canvas canvas, Rect bounds, RoundedRect shape,
               Color ink, Color pressInk, Material3Tokens tokens) {
        boolean focused = (widget.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
        ensureIndication(widget).paintLayer(canvas, bounds, shape, ink, pressInk,
                hovered(), focused, pressed(), false, null, tokens);
    }

    /// Invalidates paint safely inside or outside commit phases.
    private static void markPaintDirty(Widget widget) {
        if (!widget.isMounted()) return;
        var phase = widget.runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            widget.markDirty(DirtyDomain.PAINT);
        } else {
            var guard = widget.mountGuard();
            widget.runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) widget.markDirty(DirtyDomain.PAINT);
            });
        }
    }
}
