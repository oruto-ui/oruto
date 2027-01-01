package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.widgets.WholeControlRotationSkin;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.widgets.SkinDrawing.measureBox;

/// Circular progress track with a rotating round-capped arc.
@NotNullByDefault
final class S2SpinnerSkin implements ControlSkin<SpinnerWidget>, WholeControlRotationSkin {
    /// Normalized arc shared by every frame and density.
    private static final Path ARC = arc();

    /// Builds a three-eighths turn around the origin.
    private static Path arc() {
        var path = Path.builder();
        path.moveTo(1, 0);
        for (int i = 1; i <= 36; i++) {
            double theta = i * Math.TAU / 96;
            path.lineTo((float) Math.cos(theta), (float) Math.sin(theta));
        }
        return path.build();
    }

    /// Matches the standard square target.
    @Override public LayoutMetrics measure(SpinnerWidget c, LayoutContext cx, BoxConstraints limits) {
        float side = c.theme().height(ControlSize.M);
        return measureBox(c, limits, side, side);
    }

    /// Maintains a constant stroke width while rotating the arc.
    @Override public void paint(SpinnerWidget c, Canvas canvas, Rect box, float scale) {
        float radius = Math.min(box.width(), box.height()) / 2 - 2;
        if (radius <= 0) return;
        var p = c.theme().palette();
        float width = Math.min(2.5f, radius);
        var track = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.surfaceActive();
        canvas.strokeCircle(box.centerX(), box.centerY(), radius, width, Brush.solid(track));
        var transform = Affine.translate(box.centerX(), box.centerY())
                .multiply(Affine.rotate((float) (Math.TAU * c.phase()))).multiply(Affine.scale(radius, radius));
        var ink = Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : p.accent());
        canvas.withTransform(transform, clip -> clip.strokePath(ARC, Stroke.width(width / radius).capRound(), ink));
    }
}
