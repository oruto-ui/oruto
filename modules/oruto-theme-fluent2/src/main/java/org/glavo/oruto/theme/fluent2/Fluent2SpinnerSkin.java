package org.glavo.oruto.theme.fluent2;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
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
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.widgets.WholeControlRotationSkin;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;

/// Windows 11 `ProgressRing` skin with crisp variable-sweep Accent arc offloaded via {@link WholeControlRotationSkin}.
@NotNullByDefault
final class Fluent2SpinnerSkin implements ControlSkin<SpinnerWidget>, WholeControlRotationSkin {
    /// Unit-radius overlapping arc slice combined across compositor sub-layers for variable sweep.
    private static final Path SECTION = buildArc(0, Math.PI / 9, 6);
    /// Stationary reduced-motion fallback arc (`240deg`).
    private static final Path REST_ARC = buildArc(0, Math.PI * 4.0 / 3.0, 36);
    /// Subtle full circular background track.
    private static final Path FULL_TRACK = buildArc(0, Math.TAU, 48);
    /// Stable compositor transform slots for variable sweep fan-out.
    private final @Unmodifiable List<CompositionSlot> slots = IntStream.range(0, 12)
            .mapToObj(i -> CompositionSlot.allocate()).toList();
    /// Common animation origin retained across commits.
    private long epoch = Long.MIN_VALUE;

    private static Path buildArc(double startAngle, double endAngle, int steps) {
        var path = Path.builder();
        path.moveTo((float) Math.cos(startAngle), (float) Math.sin(startAngle));
        for (int i = 1; i <= steps; i++) {
            double theta = startAngle + (endAngle - startAngle) * i / steps;
            path.lineTo((float) Math.cos(theta), (float) Math.sin(theta));
        }
        return path.build();
    }

    @Override
    public LayoutMetrics measure(SpinnerWidget c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 32f, 32f);
    }

    private static boolean moving(SpinnerWidget c) {
        return !c.isEffectivelyDisabled()
                && !c.environment().get(Environment.REDUCED_MOTION)
                && c.theme().motion() != ThemeMotion.REDUCED;
    }

    @Override
    public void paint(SpinnerWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        float radius = Math.min(box.width(), box.height()) * 0.5f - 2f;
        if (radius <= 0f) return;
        var p = c.theme().palette();
        drawArc(canvas, box, FULL_TRACK, Brush.solid(p.borderSubtle()), radius);
        if (!moving(c)) {
            drawArc(canvas, box, REST_ARC,
                    Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : p.accent()), radius);
        }
    }

    private static void drawArc(Canvas canvas, Rect box, Path arc, Brush ink, float radius) {
        var transform = Affine.translate(box.centerX(), box.centerY()).multiply(Affine.scale(radius, radius));
        canvas.withTransform(transform, layer -> layer.strokePath(arc, Stroke.width(3f / radius).capRound(), ink));
    }

    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            SpinnerWidget c, Rect bounds, float scale, long nowNanos) {
        if (!moving(c) || bounds.isEmpty()) {
            epoch = Long.MIN_VALUE;
            return List.of();
        }
        if (epoch == Long.MIN_VALUE) epoch = nowNanos;
        var local = new Rect(0f, 0f, bounds.width(), bounds.height());
        float radius = Math.min(local.width(), local.height()) * 0.5f - 2f;
        if (radius <= 0f) return List.of();
        var ink = Brush.solid(c.theme().palette().accent());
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
                    canvas -> drawArc(canvas, local, SECTION, ink, radius),
                    new CompositionBinding(rotation, null)));
        }
        return List.copyOf(layers);
    }
}
