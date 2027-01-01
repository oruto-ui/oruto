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
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.widgets.CircularProgressComposition;
import org.glavo.oruto.widgets.ProgressRingWidget;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.WholeControlRotationSkin;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.tokens;

/// Material Design 3 circular progress indicator skin for {@link ProgressRingWidget},
/// featuring `4dp` rounded caps, `4dp` active-to-track stop gaps, and compositor indeterminate rotation.
@NotNullByDefault
final class M3ProgressRingSkin implements ControlSkin<ProgressRingWidget>, WholeControlRotationSkin {
    /// Stationary reduced-motion fallback arc (`270deg`).
    private static final Path REST_ARC = ProgressRingWidget.buildArcPath(-Math.PI * 0.5, Math.PI, 48);
    /// Reusable Material 3 compositor fan-out sweep.
    private final CircularProgressComposition sweep = CircularProgressComposition.material3();

    @Override
    public LayoutMetrics measure(ProgressRingWidget c, LayoutContext cx, BoxConstraints limits) {
        return c.measureWithCenter(cx, limits, 40f, 4f);
    }

    private static boolean moving(ProgressRingWidget c) {
        return c.isIndeterminate()
                && !c.isEffectivelyDisabled()
                && c.animationsEnabled()
                && c.theme().motion() != ThemeMotion.REDUCED
                && tokens(c).motion() != Material3MotionScheme.REDUCED;
    }

    private static Brush activeInk(ProgressRingWidget c) {
        var colors = tokens(c).colors();
        if (c.isEffectivelyDisabled()) {
            return Brush.solid(withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA));
        }
        return Brush.solid(c.tone() == Tone.ACCENT ? colors.primary() : SkinDrawing.tone(c.tone(), c.theme().palette()));
    }

    @Override
    public void paint(ProgressRingWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        float stroke = c.resolvedStrokeWidth(4f);
        float radius = Math.min(box.width(), box.height()) * 0.5f - stroke * 0.5f;
        if (radius <= 0f) return;
        var colors = tokens(c).colors();
        var trackInk = Brush.solid(c.isEffectivelyDisabled()
                ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : colors.secondaryContainer());
        var ink = activeInk(c);

        if (c.isIndeterminate()) {
            if (c.isTrackVisible()) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, trackInk);
            }
            if (!moving(c)) {
                CircularProgressComposition.drawArc(canvas, box, REST_ARC, ink, radius, stroke);
            }
            return;
        }

        float progress = c.value();
        double start = -Math.PI * 0.5;
        if (progress <= 0f) {
            if (c.isTrackVisible()) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, trackInk);
            }
            return;
        }
        if (progress >= 1f) {
            canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, ink);
            return;
        }
        double sweepAngle = progress * Math.TAU;
        // MD3 4dp visual gap (plus half stroke cap on each side) between active arc and track.
        double gapAngle = (stroke + 4.0) / radius;
        if (c.isTrackVisible() && sweepAngle + 2.0 * gapAngle < Math.TAU) {
            double trackStart = start + sweepAngle + gapAngle;
            double trackEnd = start + Math.TAU - gapAngle;
            Path trackArc = ProgressRingWidget.buildArcPath(trackStart, trackEnd, Math.max(4, (int) Math.ceil(64 * (1f - progress))));
            CircularProgressComposition.drawArc(canvas, box, trackArc, trackInk, radius, stroke);
        }
        Path activeArc = ProgressRingWidget.buildArcPath(start, start + sweepAngle, Math.max(4, (int) Math.ceil(64 * progress)));
        CircularProgressComposition.drawArc(canvas, box, activeArc, ink, radius, stroke);
    }

    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ProgressRingWidget c, Rect bounds, float scale, long nowNanos) {
        float stroke = c.resolvedStrokeWidth(4f);
        float radius = Math.min(bounds.width(), bounds.height()) * 0.5f - stroke * 0.5f;
        return sweep.buildLayers(moving(c), bounds, radius, stroke, activeInk(c), nowNanos);
    }
}
