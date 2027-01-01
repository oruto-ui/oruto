package org.glavo.oruto.theme.fluent2;

import java.util.IdentityHashMap;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.Subscription;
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
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeContrast;
import org.glavo.oruto.theme.ThemePaintSupport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// WinUI 3 / Fluent 2 {@link Indication} painting subtle hover, pressed, and drag surface plates
/// plus crisp focus-visible outlines driven synchronously by {@link InteractionSource}.
///
/// Allocates zero frame tickers and zero state for {@code PseudoState}-only idle controls.
@NotNullByDefault
public final class Fluent2Indication implements Indication {
    /// Shared singleton bound to {@code Environment.INDICATION} by {@link Fluent2Theme}.
    public static final Fluent2Indication INSTANCE = new Fluent2Indication();

    /// WinUI subtle hover plate opacity (light mode).
    private static final float HOVER_ALPHA_LIGHT = 0.045f;
    /// WinUI subtle hover plate opacity (dark mode).
    private static final float HOVER_ALPHA_DARK = 0.06f;
    /// WinUI subtle press plate opacity (light mode).
    private static final float PRESS_ALPHA_LIGHT = 0.085f;
    /// WinUI subtle press plate opacity (dark mode).
    private static final float PRESS_ALPHA_DARK = 0.04f;
    /// WinUI drag plate opacity.
    private static final float DRAG_ALPHA = 0.10f;

    /// Singleton holder.
    private Fluent2Indication() {}

    /// Attaches a zero-ticker Fluent 2 plate observer to {@code owner} and {@code source}.
    @Override
    public IndicationInstance attach(Widget owner, InteractionSource source) {
        return new Instance(owner, source);
    }

    /// Mount-scoped Fluent 2 feedback presenter driven synchronously by an {@link InteractionSource}.
    @NotNullByDefault
    private static final class Instance implements IndicationInstance {
        /// Owning mounted widget.
        private final Widget owner;
        /// Observed interaction source.
        private final InteractionSource source;
        /// Active subscription handle.
        private final Subscription subscription;
        /// Sparse per-part focus-visible counts populated from {@link FocusInteraction}.
        private @Nullable IdentityHashMap<@Nullable PartId, Integer> focusVisibleCounts;
        /// Sparse per-part active drag counts populated from {@link DragInteraction}.
        private @Nullable IdentityHashMap<@Nullable PartId, Integer> dragCounts;

        /// Subscribes synchronously to {@code source}.
        Instance(Widget owner, InteractionSource source) {
            this.owner = owner;
            this.source = source;
            this.subscription = source.subscribe(this::onInteraction);
        }

        /// Updates per-part counters and invalidates paint safely.
        private void onInteraction(Interaction interaction) {
            switch (interaction) {
                case FocusInteraction.Focus focus -> {
                    if (focus.focusVisible()) {
                        focusVisibleCounts = ThemePaintSupport.adjustPartCount(focusVisibleCounts, focus.partId(), 1);
                    }
                }
                case FocusInteraction.Unfocus unfocus -> {
                    if (unfocus.focus().focusVisible()) {
                        focusVisibleCounts = ThemePaintSupport.adjustPartCount(focusVisibleCounts, unfocus.partId(), -1);
                    }
                }
                case DragInteraction.Start start ->
                        dragCounts = ThemePaintSupport.adjustPartCount(dragCounts, start.partId(), 1);
                case DragInteraction.Stop stop ->
                        dragCounts = ThemePaintSupport.adjustPartCount(dragCounts, stop.partId(), -1);
                case DragInteraction.Cancel cancel ->
                        dragCounts = ThemePaintSupport.adjustPartCount(dragCounts, cancel.partId(), -1);
                default -> {}
            }
            ThemePaintSupport.markPaintDirty(owner);
        }

        /// Paints the WinUI 3 subtle surface plate and optional keyboard focus outline clipped to {@code shape}.
        @Override
        public void paint(Canvas canvas, Rect bounds, RoundedRect shape, Color ink, @Nullable PartId part) {
            if (shape.bounds().isEmpty()) return;
            var theme = Theme.from(owner.environment());
            boolean dark = theme.appearance() == ThemeAppearance.DARK;
            boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;

            float alpha = 0f;
            if (ThemePaintSupport.partCount(dragCounts, part) > 0) {
                alpha = DRAG_ALPHA;
            } else if (source.peekPressed(part)) {
                alpha = dark ? PRESS_ALPHA_DARK : PRESS_ALPHA_LIGHT;
            } else if (source.peekHovered(part)) {
                alpha = dark ? HOVER_ALPHA_DARK : HOVER_ALPHA_LIGHT;
            }
            if (alpha > 0f) {
                Color tint = hc ? theme.palette().focusRing() : ink;
                canvas.fillRoundedRect(shape, Brush.solid(ThemeContrast.withAlpha(tint, alpha)));
            }

            if (ThemePaintSupport.partCount(focusVisibleCounts, part) > 0) {
                float stroke = hc ? 2.5f : 2f;
                canvas.strokeRoundedRect(
                        RoundedRect.of(shape.bounds().inset(stroke * 0.5f, stroke * 0.5f), shape.radii()),
                        stroke, Brush.solid(theme.palette().focusRing()));
            }
        }

        /// Detaches the subscription and clears sparse counters cleanly.
        @Override
        public void detach() {
            subscription.unsubscribe();
            if (focusVisibleCounts != null) focusVisibleCounts.clear();
            if (dragCounts != null) dragCounts.clear();
        }
    }
}
