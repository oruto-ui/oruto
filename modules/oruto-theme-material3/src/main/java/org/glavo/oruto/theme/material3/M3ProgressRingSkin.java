package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.theme.ThemeMotion;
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
    /// Overlapping round-ended sections for indeterminate fan-out.
    private static final Path SECTION = ProgressRingWidget.buildArcPath(0, Math.PI / 10, 6);
    /// Stationary reduced-motion fallback arc (`270deg`).
    private static final Path REST_ARC = ProgressRingWidget.buildArcPath(-Math.PI * 0.5, Math.PI, 48);
    /// Stable per-section transform slots.
    private final @Unmodifiable List<CompositionSlot> slots = IntStream.range(0, 15)
            .mapToObj(_ -> CompositionSlot.allocate()).toList();
    /// Common cycle origin retained across redraws.
    private long epoch = Long.MIN_VALUE;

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
                drawArc(canvas, box, REST_ARC, ink, radius, stroke);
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
        double sweep = progress * Math.TAU;
        // MD3 4dp visual gap (plus half stroke cap on each side) between active arc and track.
        double gapAngle = (stroke + 4.0) / radius;
        if (c.isTrackVisible() && sweep + 2.0 * gapAngle < Math.TAU) {
            double trackStart = start + sweep + gapAngle;
            double trackEnd = start + Math.TAU - gapAngle;
            Path trackArc = ProgressRingWidget.buildArcPath(trackStart, trackEnd, Math.max(4, (int) Math.ceil(64 * (1f - progress))));
            drawArc(canvas, box, trackArc, trackInk, radius, stroke);
        }
        Path activeArc = ProgressRingWidget.buildArcPath(start, start + sweep, Math.max(4, (int) Math.ceil(64 * progress)));
        drawArc(canvas, box, activeArc, ink, radius, stroke);
    }

    private static void drawArc(Canvas canvas, Rect box, Path arc, Brush ink, float radius, float stroke) {
        var transform = Affine.translate(box.centerX(), box.centerY()).multiply(Affine.scale(radius, radius));
        canvas.withTransform(transform, layer -> layer.strokePath(arc, Stroke.width(stroke / radius).capRound(), ink));
    }

    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ProgressRingWidget c, Rect bounds, float scale, long nowNanos) {
        if (!moving(c) || bounds.isEmpty()) {
            epoch = Long.MIN_VALUE;
            return List.of();
        }
        if (epoch == Long.MIN_VALUE) epoch = nowNanos;
        var local = new Rect(0f, 0f, bounds.width(), bounds.height());
        float stroke = c.resolvedStrokeWidth(4f);
        float radius = Math.min(local.width(), local.height()) * 0.5f - stroke * 0.5f;
        if (radius <= 0f) return List.of();
        var ink = activeInk(c);
        var easing = new CompositionCurve.CubicBezier(0.4f, 0f, 0.2f, 1f);
        var layers = new ArrayList<CompositionSubLayer>(slots.size());
        for (int i = 0; i < slots.size(); i++) {
            float angle = (float) Math.toRadians(54 + i * 18);
            var motion = new ScalarMotion.Keyframes(List.of(
                    new ScalarMotion.Keyframe(0f, 0f, easing),
                    new ScalarMotion.Keyframe(0.5f, angle, easing),
                    new ScalarMotion.Keyframe(1f, (float) Math.TAU, easing)),
                    epoch, 2_666_666_666L, CompositionRepeat.LOOP);
            var rotation = MotionTransformTrack.rotation(slots.get(i).id(), motion, bounds.centerX(), bounds.centerY());
            layers.add(new CompositionSubLayer(i + 1,
                    canvas -> drawArc(canvas, local, SECTION, ink, radius, stroke),
                    new CompositionBinding(rotation, null)));
        }
        return List.copyOf(layers);
    }
}
