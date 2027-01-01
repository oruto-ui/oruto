package org.glavo.oruto.theme.material3;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.interaction.DragInteraction;
import org.glavo.oruto.core.interaction.FocusInteraction;
import org.glavo.oruto.core.interaction.HoverInteraction;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.interaction.IndicationInstance;
import org.glavo.oruto.core.interaction.Interaction;
import org.glavo.oruto.core.interaction.InteractionSource;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 {@link Indication} combining a single cross-faded state layer with {@link M3Ripple}.
@NotNullByDefault
public final class M3Indication implements Indication {
    /// Shared singleton bound to {@code Environment.INDICATION} by {@link Material3Theme}.
    public static final M3Indication INSTANCE = new M3Indication();

    /// Singleton holder.
    private M3Indication() {}

    /// Attaches a mount-scoped Material 3 ripple and state-layer presenter to {@code owner} and {@code source}.
    @Override
    public Instance attach(Widget owner, InteractionSource source) {
        return new Instance(owner, source);
    }

    /// Paints the canonical MD3 single-layer state overlay cross-faded with an active {@link M3Ripple}.
    /// Passing a {@code null} {@code bounds} or {@code splashCentered == true} centers the splash on {@code shape}.
    public static void paintStateLayer(
            Widget owner,
            Canvas canvas,
            @Nullable Rect bounds,
            RoundedRect shape,
            Color ink,
            Color pressInk,
            boolean hover,
            boolean focus,
            boolean pressed,
            boolean dragged,
            boolean splashVisible,
            boolean splashCentered,
            SpringDriver stateSpring,
            M3Ripple ripple,
            Material3Tokens tokens
    ) {
        boolean splashActive = splashVisible && ripple.isPressed();
        float target = splashActive ? 0f
                : M3StateLayer.alpha(hover, focus, pressed && !splashVisible, dragged);
        float alpha = stateSpring.animateTo(owner, target, tokens.motion().fastEffects());
        if (splashVisible) {
            alpha *= 1f - ripple.fadeAlpha();
        }
        if (alpha > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(ink, alpha)));
        }
        if (splashVisible) {
            if (bounds == null || splashCentered) {
                ripple.paintCentered(canvas, shape, pressInk);
            } else {
                ripple.paint(canvas, bounds, shape, pressInk);
            }
        }
    }

    /// Mount-scoped Material 3 feedback presenter driven synchronously by an {@link InteractionSource}.
    @NotNullByDefault
    public static final class Instance implements IndicationInstance {
        /// Owning widget.
        private final Widget owner;
        /// Observed interaction source.
        private final InteractionSource source;
        /// Active listener registration.
        private final Subscription subscription;
        /// Shared bounded ripple for mutually exclusive press targets.
        private final M3Ripple ripple = new M3Ripple();
        /// Per-part (or whole-widget) state-layer opacity springs.
        private final Map<Object, SpringDriver> stateSprings = new HashMap<>(2);
        /// Part receiving the most recent press, retained through release fade-out.
        private @Nullable PartId originPart;
        /// Whether the most recent press originated from keyboard or semantic activation.
        private boolean pressCentered;
        /// Sparse per-part focus-visible counts populated from {@link FocusInteraction}.
        private @Nullable IdentityHashMap<@Nullable PartId, Integer> focusVisibleCounts;
        /// Sparse per-part drag counts populated from {@link DragInteraction}.
        private @Nullable IdentityHashMap<@Nullable PartId, Integer> dragCounts;

        /// Subscribes synchronously to {@code source}.
        Instance(Widget owner, InteractionSource source) {
            this.owner = owner;
            this.source = source;
            this.subscription = source.subscribe(this::onInteraction);
        }

        /// Reacts synchronously to paired interaction events without dropping same-frame press+release.
        private void onInteraction(Interaction interaction) {
            switch (interaction) {
                case PressInteraction.Press press -> {
                    originPart = press.partId();
                    pressCentered = press.keyboard();
                    ripple.trigger(owner, press.localX(), press.localY());
                }
                case PressInteraction.Release _ -> {
                    if (!source.peekPressed()) ripple.release();
                }
                case PressInteraction.Cancel _ -> {
                    if (!source.peekPressed()) ripple.cancel();
                }
                case HoverInteraction _ -> markPaintDirty(owner);
                case FocusInteraction.Focus focus -> {
                    if (focus.focusVisible()) {
                        focusVisibleCounts = adjust(focusVisibleCounts, focus.partId(), 1);
                    }
                    markPaintDirty(owner);
                }
                case FocusInteraction.Unfocus unfocus -> {
                    if (unfocus.focus().focusVisible()) {
                        focusVisibleCounts = adjust(focusVisibleCounts, unfocus.partId(), -1);
                    }
                    markPaintDirty(owner);
                }
                case DragInteraction.Start start -> {
                    dragCounts = adjust(dragCounts, start.partId(), 1);
                    markPaintDirty(owner);
                }
                case DragInteraction.Stop stop -> {
                    dragCounts = adjust(dragCounts, stop.partId(), -1);
                    markPaintDirty(owner);
                }
                case DragInteraction.Cancel cancel -> {
                    dragCounts = adjust(dragCounts, cancel.partId(), -1);
                    markPaintDirty(owner);
                }
            }
        }

        /// Returns the spring controlling state-layer opacity for {@code part}.
        private SpringDriver stateSpring(@Nullable PartId part) {
            Object key = part == null ? "state" : part;
            return stateSprings.computeIfAbsent(key, _ -> Material3MotionScheme.springDriver());
        }

        /// Paints feedback using interaction state tracked from the attached {@link InteractionSource}.
        @Override
        public void paint(Canvas canvas, Rect bounds, RoundedRect shape, Color ink, @Nullable PartId part) {
            if (shape.bounds().isEmpty()) return;
            boolean hovered = source.peekHovered(part);
            boolean pressed = source.peekPressed(part);
            boolean focused = count(focusVisibleCounts, part) > 0
                    || (part == null && (owner.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0);
            boolean dragged = count(dragCounts, part) > 0;
            paintLayer(canvas, bounds, shape, ink, ink, hovered, focused, pressed, dragged, part,
                    Material3Tokens.from(owner.environment()));
        }

        /// Paints a single-layer MD3 state overlay and ripple with explicit state flags and inks.
        public void paintLayer(
                Canvas canvas,
                @Nullable Rect bounds,
                RoundedRect shape,
                Color ink,
                Color pressInk,
                boolean hover,
                boolean focus,
                boolean pressed,
                boolean dragged,
                @Nullable PartId part,
                Material3Tokens tokens
        ) {
            boolean splashVisible = (part == null || part == originPart) && ripple.isVisible();
            paintStateLayer(owner, canvas, bounds, shape, ink, pressInk,
                    hover, focus, pressed, dragged, splashVisible, pressCentered,
                    stateSpring(part), ripple, tokens);
        }

        /// Cancels active ripples, detaches springs, and unsubscribes from {@code source}.
        @Override
        public void detach() {
            subscription.unsubscribe();
            ripple.detach();
            stateSprings.values().forEach(SpringDriver::detach);
            stateSprings.clear();
            originPart = null;
            pressCentered = false;
            if (focusVisibleCounts != null) focusVisibleCounts.clear();
            if (dragCounts != null) dragCounts.clear();
        }
    }

    /// Adjusts a sparse part counter map, allocating only when positive.
    private static @Nullable IdentityHashMap<@Nullable PartId, Integer> adjust(
            @Nullable IdentityHashMap<@Nullable PartId, Integer> map,
            @Nullable PartId part,
            int delta
    ) {
        if (delta > 0) {
            if (map == null) map = new IdentityHashMap<>(2);
            map.put(part, map.getOrDefault(part, 0) + delta);
            return map;
        }
        if (map == null) return null;
        int next = map.getOrDefault(part, 0) + delta;
        if (next <= 0) map.remove(part);
        else map.put(part, next);
        return map;
    }

    /// Reads a sparse part counter map safely.
    private static int count(@Nullable IdentityHashMap<@Nullable PartId, Integer> map, @Nullable PartId part) {
        return map == null ? 0 : map.getOrDefault(part, 0);
    }

    /// Invalidates paint immediately in interactive phases or defers until after commit.
    private static void markPaintDirty(Widget owner) {
        if (!owner.isMounted()) return;
        var phase = owner.runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            owner.markDirty(DirtyDomain.PAINT);
        } else {
            var guard = owner.mountGuard();
            owner.runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) owner.markDirty(DirtyDomain.PAINT);
            });
        }
    }
}
