package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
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
import org.glavo.oruto.widgets.Spinner;
import org.glavo.oruto.widgets.WholeControlRotationSkin;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 circular progress indicator offloaded via `WholeControlRotationSkin`.
@NotNullByDefault
final class M3SpinnerSkin implements ControlSkin<Spinner>, WholeControlRotationSkin {
    /// Overlapping round-ended sections cover an 18 to 270 degree sweep.
    private static final Path SECTION = buildArc(0, Math.PI / 10, 6);
    /// Stationary reduced-motion arc.
    private static final Path REST = buildArc(0, Math.PI * 1.5, 48);
    /// Stable per-section transform slots.
    private final @Unmodifiable List<CompositionSlot> slots = java.util.stream.IntStream.range(0, 15)
            .mapToObj(i -> CompositionSlot.allocate()).toList();
    /// Common cycle origin retained across redraws.
    private long epoch = Long.MIN_VALUE;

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
        if (!moving(c)) drawArc(c, canvas, box, REST);
    }

    /// Matches the widget's rotation policy.
    private boolean moving(Spinner c) {
        return !c.isEffectivelyDisabled() && !c.environment().get(Environment.REDUCED_MOTION)
                && tokens(c).motion() != Material3MotionScheme.REDUCED;
    }

    /// Paints one round-ended section in control-local coordinates.
    private void drawArc(Spinner c, Canvas canvas, Rect box, Path arc) {
        float radius = Math.min(box.width(), box.height()) / 2f - 3f;
        if (radius <= 0f) return;
        var colors = tokens(c).colors();
        var transform = Affine.translate(box.centerX(), box.centerY()).multiply(Affine.scale(radius, radius));
        var ink = Brush.solid(c.isEffectivelyDisabled() ? withAlpha(colors.onSurface(), 0.38f) : colors.primary());
        canvas.withTransform(transform, layer -> layer.strokePath(arc, Stroke.width(4f / radius).capRound(), ink));
    }

    /// Fans sections out from a common tail and gathers them at the head while the parent rotates.
    @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            Spinner c, Rect bounds, float scale, long nowNanos) {
        if (!moving(c) || bounds.isEmpty()) {
            epoch = Long.MIN_VALUE;
            return List.of();
        }
        if (epoch == Long.MIN_VALUE) epoch = nowNanos;
        var local = new Rect(0, 0, bounds.width(), bounds.height());
        var easing = new CompositionCurve.CubicBezier(.4f, 0f, .2f, 1f);
        var layers = new ArrayList<CompositionSubLayer>();
        for (int i = 0; i < slots.size(); i++) {
            float angle = (float) Math.toRadians(54 + i * 18);
            var motion = new ScalarMotion.Keyframes(List.of(
                    new ScalarMotion.Keyframe(0f, 0f, easing),
                    new ScalarMotion.Keyframe(.5f, angle, easing),
                    new ScalarMotion.Keyframe(1f, (float) Math.TAU, easing)),
                    epoch, 1_333_333_333L, CompositionRepeat.LOOP);
            var rotation = MotionTransformTrack.rotation(slots.get(i).id(), motion, bounds.centerX(), bounds.centerY());
            layers.add(new CompositionSubLayer(i + 1, layer -> drawArc(c, layer, local, SECTION),
                    new CompositionBinding(rotation, null)));
        }
        return List.copyOf(layers);
    }
}
