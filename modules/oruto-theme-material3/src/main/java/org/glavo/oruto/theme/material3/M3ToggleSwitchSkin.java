package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.IndependentCompositionSkin;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.theme.Density;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.ToggleSwitchWidget.*;

/// Material Design 3 `52x32dp` switch with compositor-offloaded thumb slide and checked vector icon.
@NotNullByDefault
final class M3ToggleSwitchSkin extends M3InteractiveSkin<ToggleSwitchWidget> implements IndependentCompositionSkin, ToggleSwitchWidget.TrackGeometry {
    /// The halo follows thumb translation without inheriting its scale.
    private final CompositionSlot haloSlot = CompositionSlot.allocate();

    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    /// Exact thumb travel between unchecked and checked positions.
    @Override
    public float thumbTravel(ToggleSwitchWidget control) { return 20f; }

    /// Reserves the `52x32dp` track, touch halo padding, and optional `bodyLarge` label.
    @Override
    public LayoutMetrics measure(ToggleSwitchWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), tokens(c).typography().bodyLarge());
        float inline = c.label().isEmpty() ? 60f : 68f + advance(c, caption, c.label());
        float block = c.theme().density() == Density.COMPACT ? 40f : 48f;
        return measureBox(c, limits, inline, block);
    }

    /// Paints the MD3 pill track, optional fallback thumb, caption, and focus ring.
    @Override
    public void paint(ToggleSwitchWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean checked = c.visualChecked();
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);

        var track = slot(c, box, 4f, 52f, 32f);
        var shape = c.partShape(TRACK, rounded(track, 16f));
        var trackDefault = checked
                ? (disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.primary())
                : (disabled ? withAlpha(colors.surfaceContainerHighest(), 0.12f) : colors.surfaceContainerHighest());
        canvas.fillRoundedRect(shape, c.partBrush(TRACK, trackDefault));
        var edgeDefault = disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.outline();
        c.paintPartBorder(TRACK, canvas, shape, checked ? 0f : 2f, edgeDefault);

        if (!c.usesIndependentComposition()) {
            float position = c.thumbPosition();
            float targetDiameter = pressed ? 28f : (checked ? 24f : 16f);
            float diameter = feedback.spring("diameter").animateTo(c, targetDiameter, tokens.motion().fastSpatial());
            var thumb = slot(c, track, 16f + 20f * position - diameter / 2f, diameter, diameter);
            paintHalo(c, canvas, thumb);
            paintThumb(c, canvas, thumb);
        }

        var labelInk = c.partInk(LABEL, disabled
                ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.onSurface());
        canvas.withClip(box, clip -> text(c, clip, box, 68f, caption, labelInk));
        outerFocusRing(c, canvas, box, track, 16f, null, tokens);
    }

    /// Centers the circular state layer on the handle, extending beyond the track.
    private void paintHalo(ToggleSwitchWidget c, Canvas canvas, Rect thumb) {
        if (c.isEffectivelyDisabled()) return;
        var colors = tokens(c).colors();
        var halo = new Rect(thumb.centerX() - 20f, thumb.centerY() - 20f, 40f, 40f);
        feedback.halo(c, canvas, halo, c.visualChecked() ? colors.primary() : colors.onSurface(),
                c.hasPseudoState(PseudoState.HOVERED), c.hasPseudoState(PseudoState.FOCUS_VISIBLE),
                c.hasPseudoState(PseudoState.PRESSED), null);
    }

    /// Uses the same interactive handle and checkmark colors in both rendering paths.
    private static void paintThumb(ToggleSwitchWidget c, Canvas canvas, Rect thumb) {
        var colors = tokens(c).colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean on = c.visualChecked();
        boolean engaged = c.hasPseudoState(PseudoState.HOVERED) || c.hasPseudoState(PseudoState.FOCUS_VISIBLE)
                || c.hasPseudoState(PseudoState.PRESSED);
        var fill = on
                ? (disabled ? colors.surface() : engaged ? colors.primaryContainer() : colors.onPrimary())
                : (disabled ? withAlpha(colors.onSurface(), 0.38f) : engaged ? colors.onSurfaceVariant() : colors.outline());
        c.paintPartCircle(THUMB, canvas, thumb, fill, 0f, colors.outline(), null);
        if (on) {
            var icon = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                    : colors.primary();
            var iconBox = new Rect(thumb.centerX() - 8f, thumb.centerY() - 8f, 16f, 16f);
            drawCheckmark(canvas, iconBox, icon, 1.8f);
        }
    }

    /// Lifts the sliding, growing MD3 thumb onto an independent compositor transform layer.
    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ToggleSwitchWidget c, Rect bounds, float scale, long nowNanos) {
        if (bounds.isEmpty() || !c.usesIndependentComposition()) return List.of();
        boolean pressed = !c.isEffectivelyDisabled() && c.hasPseudoState(PseudoState.PRESSED);
        var local = new Rect(0f, 0f, bounds.width(), bounds.height());
        var track = slot(c, local, 4f, 52f, 32f);
        float maxDiameter = pressed ? 28f : 24f;
        var startThumb = slot(c, track, 16f - maxDiameter / 2f, maxDiameter, maxDiameter);
        var endThumb = slot(c, track, 36f - maxDiameter / 2f, maxDiameter, maxDiameter);
        float pivotX = bounds.x() + startThumb.centerX();
        float pivotY = bounds.y() + startThumb.centerY();

        var binding = c.thumbCompositionBinding(endThumb.x() - startThumb.x(), endThumb.y() - startThumb.y(),
                pressed ? 1f : 16f / 24f, 1f, pivotX, pivotY, nowNanos);
        var thumb = new CompositionSubLayer(1, canvas -> paintThumb(c, canvas, startThumb), binding);
        if (c.isEffectivelyDisabled() || !(binding.transformTrack() instanceof MotionTransformTrack trackMotion)) {
            return List.of(thumb);
        }
        var translation = MotionTransformTrack.translation(haloSlot.id(), trackMotion.translateX(), trackMotion.translateY());
        var halo = new CompositionSubLayer(2, canvas -> paintHalo(c, canvas, startThumb),
                new CompositionBinding(translation, null));
        return List.of(halo, thumb);
    }
}
