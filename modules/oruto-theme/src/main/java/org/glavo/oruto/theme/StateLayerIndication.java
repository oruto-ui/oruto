package org.glavo.oruto.theme;

import java.util.IdentityHashMap;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.interaction.DragInteraction;
import org.glavo.oruto.core.interaction.FocusInteraction;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.interaction.IndicationInstance;
import org.glavo.oruto.core.interaction.Interaction;
import org.glavo.oruto.core.interaction.InteractionSource;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Lightweight default {@link Indication} painting subtle theme-aware state overlays with zero idle tickers.
@NotNullByDefault
public final class StateLayerIndication implements Indication {
    /// Shared singleton bound as the default {@code Environment.INDICATION} for non-ripple themes.
    public static final StateLayerIndication INSTANCE = new StateLayerIndication();

    /// Hover overlay opacity.
    private static final float HOVER_ALPHA = 0.06f;
    /// Focus overlay opacity.
    private static final float FOCUS_ALPHA = 0.08f;
    /// Press overlay opacity.
    private static final float PRESS_ALPHA = 0.12f;
    /// Drag overlay opacity.
    private static final float DRAG_ALPHA = 0.14f;

    /// Singleton holder.
    private StateLayerIndication() {}

    /// Attaches a zero-ticker state-layer observer to {@code owner} and {@code source}.
    @Override
    public IndicationInstance attach(Widget owner, InteractionSource source) {
        return new Instance(owner, source);
    }

    /// Per-mount state-layer presenter reacting synchronously to {@link InteractionSource} events.
    @NotNullByDefault
    private static final class Instance implements IndicationInstance {
        /// Owning mounted widget.
        private final Widget owner;
        /// Observed interaction stream.
        private final InteractionSource source;
        /// Active subscription handle.
        private final Subscription subscription;
        /// Lazily allocated focus-visible counts keyed by part identity.
        private @Nullable IdentityHashMap<@Nullable PartId, Integer> focusVisibleCounts;
        /// Lazily allocated active drag counts keyed by part identity.
        private @Nullable IdentityHashMap<@Nullable PartId, Integer> dragCounts;

        /// Subscribes synchronously to {@code source}.
        Instance(Widget owner, InteractionSource source) {
            this.owner = owner;
            this.source = source;
            this.subscription = source.subscribe(this::onInteraction);
        }

        /// Updates local part counts and requests a paint pass when safe.
        private void onInteraction(Interaction interaction) {
            switch (interaction) {
                case FocusInteraction.Focus focus -> {
                    if (focus.focusVisible()) {
                        focusVisibleCounts = adjust(focusVisibleCounts, focus.partId(), 1);
                    }
                }
                case FocusInteraction.Unfocus unfocus -> {
                    if (unfocus.focus().focusVisible()) {
                        focusVisibleCounts = adjust(focusVisibleCounts, unfocus.partId(), -1);
                    }
                }
                case DragInteraction.Start start -> dragCounts = adjust(dragCounts, start.partId(), 1);
                case DragInteraction.Stop stop -> dragCounts = adjust(dragCounts, stop.partId(), -1);
                case DragInteraction.Cancel cancel -> dragCounts = adjust(dragCounts, cancel.partId(), -1);
                default -> {}
            }
            markPaintDirty(owner);
        }

        /// Paints the highest-priority active state overlay clipped to {@code shape}.
        @Override
        public void paint(Canvas canvas, Rect bounds, RoundedRect shape, Color ink, @Nullable PartId part) {
            if (shape.bounds().isEmpty()) return;
            float alpha = 0f;
            if (count(dragCounts, part) > 0) alpha = DRAG_ALPHA;
            else if (source.peekPressed(part)) alpha = PRESS_ALPHA;
            else if (count(focusVisibleCounts, part) > 0) alpha = FOCUS_ALPHA;
            else if (source.peekHovered(part)) alpha = HOVER_ALPHA;
            if (alpha <= 0f) return;
            var theme = Theme.from(owner.environment());
            Color tint = theme.appearance() == ThemeAppearance.HIGH_CONTRAST
                    ? theme.palette().focusRing()
                    : ink;
            canvas.fillRoundedRect(shape, Brush.solid(ThemeContrast.withAlpha(tint, alpha)));
        }

        /// Unsubscribes cleanly on unmount or theme switch.
        @Override
        public void detach() {
            subscription.unsubscribe();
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
