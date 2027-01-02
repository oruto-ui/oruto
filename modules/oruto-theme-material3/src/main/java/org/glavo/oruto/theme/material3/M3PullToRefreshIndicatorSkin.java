package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.theme.material3.component.M3LoadingIndicatorWidget;
import org.glavo.oruto.widgets.PullToRefreshIndicatorSkin;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 pull-to-refresh indicator skin supporting both Classic spinning circular arcs
/// (`40dp` `surfaceContainerLow`) and Expressive morphing polygon badges (`48dp` `primaryContainer`).
@NotNullByDefault
final class M3PullToRefreshIndicatorSkin implements PullToRefreshIndicatorSkin {
    /// Shared stateless singleton registered on Material 3 themes.
    static final M3PullToRefreshIndicatorSkin INSTANCE = new M3PullToRefreshIndicatorSkin();

    /// Classic Material 3 circular badge diameter in dp.
    private static final float CLASSIC_SIZE = 40f;
    /// Expressive Material 3 contained morph badge diameter in dp.
    private static final float EXPRESSIVE_SIZE = 48f;
    /// Reusable contour buffer guarded by synchronization (single UI-thread painter in normal use).
    private static final float[] SCRATCH = new float[M3LoadingIndicatorWidget.MORPH_SCRATCH_LENGTH];

    private M3PullToRefreshIndicatorSkin() {}

    @Override
    public void paintIndicator(Canvas canvas, Rect localBounds, Theme theme,
                               float pullDistance, float threshold, float maxPull,
                               boolean refreshing, float spinAngle, long elapsedNanos,
                               boolean animationsEnabled) {
        if (localBounds.isEmpty() || (pullDistance <= 0.5f && !refreshing)) return;
        var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return;
        var colors = tokens.colors();
        float progress = Math.clamp(pullDistance / Math.max(1f, threshold), 0f, 1f);
        boolean reducedMotion = !animationsEnabled
                || theme.motion() == ThemeMotion.REDUCED
                || tokens.motion() == Material3MotionScheme.REDUCED;
        boolean expressive = tokens.motion().expressive();

        float diameter = expressive ? EXPRESSIVE_SIZE : CLASSIC_SIZE;
        float radius = diameter * 0.5f;
        float cx = localBounds.centerX();
        float cy = Math.max(radius + 4f, Math.min(pullDistance, maxPull) - radius);
        var badgeRect = new Rect(cx - radius, cy - radius, diameter, diameter);
        var badgeShape = RoundedRect.of(badgeRect, CornerRadii.all(radius));

        Material3Elevation.drawElevation(canvas, badgeShape, colors, 2, 1f);
        Color container = expressive ? colors.primaryContainer() : colors.surfaceContainerLow();
        canvas.fillCircle(cx, cy, radius, Brush.solid(container));

        if (expressive) {
            float scale = refreshing ? 1f : (0.35f + 0.65f * progress);
            float shapeRadius = (30f * 0.5f) * scale;
            float dragAngle = refreshing ? 0f : progress * (float) (Math.PI * 0.75);
            boolean animate = refreshing && !reducedMotion;
            Path path;
            synchronized (SCRATCH) {
                path = M3LoadingIndicatorWidget.evalMorphPath(
                        M3LoadingIndicatorWidget.DEFAULT_SHAPES,
                        animate ? elapsedNanos : 0L,
                        animate,
                        cx, cy, shapeRadius,
                        reducedMotion ? 0f : dragAngle,
                        SCRATCH);
            }
            canvas.fillPath(path, FillRule.NON_ZERO, Brush.solid(colors.onPrimaryContainer()));
        } else {
            float arcRadius = radius - 10f;
            boolean animateSpin = refreshing && !reducedMotion;
            float startAngle = animateSpin
                    ? spinAngle
                    : (-((float) Math.PI * 0.5f) + progress * (float) (Math.PI * 0.9));
            float sweepAngle = refreshing
                    ? (float) (Math.PI * 1.4)
                    : Math.max(0.2f, progress * (float) (Math.PI * 1.6));
            int segments = Math.max(8, Math.round(sweepAngle / 0.2f));
            var path = Path.builder();
            for (int i = 0; i <= segments; i++) {
                float a = startAngle + sweepAngle * (i / (float) segments);
                float px = cx + (float) Math.cos(a) * arcRadius;
                float py = cy + (float) Math.sin(a) * arcRadius;
                if (i == 0) path.moveTo(px, py);
                else path.lineTo(px, py);
            }
            canvas.strokePath(path.build(),
                    Stroke.width(3f).capRound(),
                    Brush.solid(colors.primary()));
        }
    }
}
