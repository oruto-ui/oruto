package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.widgets.Spinner;
import org.glavo.oruto.widgets.WholeControlRotationSkin;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 circular progress indicator offloaded via `WholeControlRotationSkin`.
@NotNullByDefault
final class M3SpinnerSkin implements ControlSkin<Spinner>, WholeControlRotationSkin {
    /// Precomputed normalized active arc (three-fifths turn) around the unit origin.
    private static final Path ACTIVE_ARC = buildArc(0.0, Math.TAU * 0.60, 48);
    /// Precomputed normalized inactive track arc leaving clean MD3 end gaps.
    private static final Path TRACK_ARC = buildArc(Math.TAU * 0.66, Math.TAU * 0.94, 24);

    /// Samples a circular unit arc from `startAngle` to `endAngle` in radians.
    private static Path buildArc(double startAngle, double endAngle, int steps) {
        var path = Path.builder();
        path.moveTo((float) Math.cos(startAngle), (float) Math.sin(startAngle));
        for (int i = 1; i <= steps; i++) {
            double theta = startAngle + (endAngle - startAngle) * i / steps;
            path.lineTo((float) Math.cos(theta), (float) Math.sin(theta));
        }
        return path.build();
    }

    /// Uses a square target sized to MD3 comfortable progress metrics.
    @Override
    public LayoutMetrics measure(Spinner c, LayoutContext cx, BoxConstraints limits) {
        float side = height(c.theme(), ControlSize.M);
        return measureBox(c, limits, side, side);
    }

    /// Paints a `4dp` round-capped active arc and subtle gapped secondary-container track.
    @Override
    public void paint(Spinner c, Canvas canvas, Rect box, float scale) {
        float radius = Math.min(box.width(), box.height()) / 2f - 3f;
        if (radius <= 0f) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        float strokeWidth = Math.min(4f, Math.max(2f, radius * 0.25f));
        var transform = Affine.translate(box.centerX(), box.centerY())
                .multiply(Affine.rotate((float) (Math.TAU * c.phase())))
                .multiply(Affine.scale(radius, radius));
        var activeBrush = Brush.solid(c.isEffectivelyDisabled()
                ? withAlpha(colors.onSurface(), 0.38f) : colors.primary());
        var trackBrush = Brush.solid(c.isEffectivelyDisabled()
                ? withAlpha(colors.onSurface(), 0.12f) : colors.secondaryContainer());
        var stroke = Stroke.width(strokeWidth / radius).capRound();
        canvas.withTransform(transform, rotated -> {
            rotated.strokePath(TRACK_ARC, stroke, trackBrush);
            rotated.strokePath(ACTIVE_ARC, stroke, activeBrush);
        });
    }
}
