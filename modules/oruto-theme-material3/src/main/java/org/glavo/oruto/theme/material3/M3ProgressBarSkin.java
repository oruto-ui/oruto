package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.IndependentCompositionSkin;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.ProgressBar.*;

/// Material Design 3 linear progress indicator (`4dp` track, `4dp` gap, stop dot, compositor indeterminate sweep).
@NotNullByDefault
final class M3ProgressBarSkin implements ControlSkin<ProgressBar>, IndependentCompositionSkin {
    /// Leaves comfortable block clearance around the `4dp` indicator bar.
    @Override
    public LayoutMetrics measure(ProgressBar c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 160f, Math.max(12f, c.theme().height(ControlSize.M) / 2f));
    }

    /// Paints the active bar, `4dp` gap, inactive track, and end stop indicator dot.
    @Override
    public void paint(ProgressBar c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        float width = length(c, box);
        float height = Math.min(4f, thickness(c, box));
        var track = slot(c, box, 0f, width, height);
        var trackShape = c.partShape(TRACK, rounded(track, height / 2f));
        var activeColor = disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.primary();
        var inactiveColor = disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.secondaryContainer();

        canvas.fillRoundedRect(trackShape, c.partBrush(TRACK, inactiveColor));

        if (c.isIndeterminate()) {
            if (!c.usesIndependentIndicator()) {
                float span = width * 0.36f;
                float start = (width - span) * (float) (0.5 - 0.5 * Math.cos(Math.TAU * c.phase()));
                var bar = c.partShape(INDICATOR, rounded(slot(c, track, start, span, height), height / 2f));
                canvas.withClip(trackShape, clip -> clip.fillRoundedRect(bar, c.partBrush(INDICATOR, activeColor)));
            }
        } else {
            float progress = Math.clamp(c.value(), 0f, 1f);
            float span = width * progress;
            if (span > 0f) {
                var bar = c.partShape(INDICATOR, rounded(slot(c, track, 0f, span, height), height / 2f));
                canvas.withClip(trackShape, clip -> clip.fillRoundedRect(bar, c.partBrush(INDICATOR, activeColor)));
            }
            if (progress < 1f) {
                var dotPos = slot(c, track, Math.max(0f, width - height), height, height);
                canvas.fillCircle(dotPos.centerX(), dotPos.centerY(), height / 2f, Brush.solid(activeColor));
            }
        }
        c.paintPartBorder(TRACK, canvas, trackShape, 0f, colors.outline());
    }

    /// Lifts the indeterminate sweeping segment onto a track-clipped compositor layer.
    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ProgressBar c, Rect bounds, float scale, long nowNanos) {
        if (bounds.isEmpty() || !c.isIndeterminate() || !c.usesIndependentIndicator()) return List.of();
        var tokens = tokens(c);
        var colors = tokens.colors();
        var local = new Rect(0f, 0f, bounds.width(), bounds.height());
        float width = length(c, local);
        float height = Math.min(4f, thickness(c, local));
        var track = slot(c, local, 0f, width, height);
        float span = width * 0.36f;
        if (span <= 0f) return List.of();
        var trackShape = c.partShape(TRACK, rounded(track, height / 2f));
        var startRect = slot(c, track, 0f, span, height);
        var endRect = slot(c, track, width - span, span, height);
        var bar = c.partShape(INDICATOR, rounded(startRect, height / 2f));
        var fill = c.partBrush(INDICATOR, c.isEffectivelyDisabled()
                ? withAlpha(colors.onSurface(), 0.38f) : colors.primary());
        var r = trackShape.normalizedRadii();
        float clipRadius = Math.min(Math.min(r.topLeft(), r.topRight()), Math.min(r.bottomRight(), r.bottomLeft()));
        var trackInParent = new Rect(bounds.x() + trackShape.bounds().x(), bounds.y() + trackShape.bounds().y(),
                trackShape.bounds().width(), trackShape.bounds().height());
        return List.of(new CompositionSubLayer(1,
                canvas -> canvas.fillRoundedRect(bar, fill),
                c.indeterminateBinding(trackInParent, clipRadius,
                        endRect.x() - startRect.x(), endRect.y() - startRect.y(), nowNanos)));
    }
}
