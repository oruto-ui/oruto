package org.glavo.oruto.theme.fluent2;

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

/// WinUI 3 Fluent 2 circular {@link ProgressRingWidget} skin supporting determinate Accent arcs
/// and compositor-driven indeterminate variable-sweep rotation.
@NotNullByDefault
final class Fluent2ProgressRingSkin implements ControlSkin<ProgressRingWidget>, WholeControlRotationSkin {
    /// Unit-radius overlapping arc slice combined across compositor sub-layers.
    private static final Path SECTION = ProgressRingWidget.buildArcPath(0, Math.PI / 9, 6);
    /// Stationary reduced-motion fallback arc (`240deg`).
    private static final Path REST_ARC = ProgressRingWidget.buildArcPath(-Math.PI * 0.5, Math.PI * 5.0 / 6.0, 36);
    /// Stable compositor transform slots for variable sweep fan-out.
    private final @Unmodifiable List<CompositionSlot> slots = IntStream.range(0, 12)
            .mapToObj(_ -> CompositionSlot.allocate()).toList();
    /// Common animation origin retained across commits.
    private long epoch = Long.MIN_VALUE;

    @Override
    public LayoutMetrics measure(ProgressRingWidget c, LayoutContext cx, BoxConstraints limits) {
        return c.measureWithCenter(cx, limits, 32f, 3f);
    }

    private static boolean moving(ProgressRingWidget c) {
        return c.isIndeterminate()
                && !c.isEffectivelyDisabled()
                && c.animationsEnabled()
                && c.theme().motion() != ThemeMotion.REDUCED;
    }

    private static Brush activeInk(ProgressRingWidget c) {
        var p = c.theme().palette();
        if (c.isEffectivelyDisabled()) return Brush.solid(p.textDisabled());
        return Brush.solid(c.tone() == Tone.ACCENT ? p.accent() : SkinDrawing.tone(c.tone(), p));
    }

    @Override
    public void paint(ProgressRingWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        float stroke = c.resolvedStrokeWidth(3f);
        float radius = Math.min(box.width(), box.height()) * 0.5f - stroke * 0.5f - 1f;
        if (radius <= 0f) return;
        var p = c.theme().palette();
        if (c.isTrackVisible()) {
            canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, Brush.solid(p.borderSubtle()));
        }
        var ink = activeInk(c);
        if (c.isIndeterminate()) {
            if (!moving(c)) {
                drawArc(canvas, box, REST_ARC, ink, radius, stroke);
            }
            return;
        }
        float progress = c.value();
        if (progress <= 0f) return;
        if (progress >= 1f) {
            canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, ink);
            return;
        }
        double start = -Math.PI * 0.5;
        Path arc = ProgressRingWidget.buildArcPath(start, start + progress * Math.TAU, Math.max(4, (int) Math.ceil(64 * progress)));
        drawArc(canvas, box, arc, ink, radius, stroke);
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
        float stroke = c.resolvedStrokeWidth(3f);
        float radius = Math.min(local.width(), local.height()) * 0.5f - stroke * 0.5f - 1f;
        if (radius <= 0f) return List.of();
        var ink = activeInk(c);
        var ease = new CompositionCurve.CubicBezier(0.4f, 0f, 0.2f, 1f);
        var layers = new ArrayList<CompositionSubLayer>(slots.size());
        for (int i = 0; i < slots.size(); i++) {
            float targetAngle = (float) Math.toRadians(30 + i * 20);
            var motion = new ScalarMotion.Keyframes(List.of(
                    new ScalarMotion.Keyframe(0f, 0f, ease),
                    new ScalarMotion.Keyframe(0.5f, targetAngle, ease),
                    new ScalarMotion.Keyframe(1f, (float) Math.TAU, ease)),
                    epoch, 2_000_000_000L, CompositionRepeat.LOOP);
            var rotation = MotionTransformTrack.rotation(slots.get(i).id(), motion, bounds.centerX(), bounds.centerY());
            layers.add(new CompositionSubLayer(i + 1,
                    canvas -> drawArc(canvas, local, SECTION, ink, radius, stroke),
                    new CompositionBinding(rotation, null)));
        }
        return List.copyOf(layers);
    }
}
