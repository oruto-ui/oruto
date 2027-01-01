package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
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
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.widgets.WholeControlRotationSkin;
import org.glavo.oruto.theme.ThemeMotion;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;

/// Material Design 3 circular progress indicator offloaded via `WholeControlRotationSkin`.
@NotNullByDefault
final class M3SpinnerSkin implements ControlSkin<SpinnerWidget>, WholeControlRotationSkin {
    /// Overlapping round-ended sections cover an 18 to 270 degree sweep.
    private static final Path SECTION = buildArc(0, Math.PI / 10, 6);
    /// Stationary reduced-motion active arc (`270deg`).
    private static final Path REST = buildArc(0, Math.PI * 1.5, 48);
    /// Stationary reduced-motion track arc spanning the remainder with `4dp` gaps at radius `18dp`.
    private static final Path REST_TRACK = buildArc(Math.PI * 1.5 + 8.0 / 18.0, Math.TAU - 8.0 / 18.0, 16);
    /// Full circular track path used behind the animated indeterminate sweep.
    private static final Path FULL_TRACK = buildArc(0, Math.TAU, 48);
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

    /// Uses the canonical `40x40dp` MD3 circular progress indicator size.
    @Override
    public LayoutMetrics measure(SpinnerWidget c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 40f, 40f);
    }

    /// Paints a `4dp` round-capped active arc and subtle `secondaryContainer` track.
    @Override
    public void paint(SpinnerWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        float radius = Math.min(box.width(), box.height()) / 2f - 2f;
        if (radius <= 0f) return;
        var colors = tokens(c).colors();
        var trackColor = c.isEffectivelyDisabled()
                ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : colors.secondaryContainer();
        if (!moving(c)) {
            drawArc(c, canvas, box, REST_TRACK, Brush.solid(trackColor), radius);
            drawArc(c, canvas, box, REST, Brush.solid(c.isEffectivelyDisabled()
                    ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.primary()), radius);
        } else {
            drawArc(c, canvas, box, FULL_TRACK, Brush.solid(trackColor), radius);
        }
    }

    /// Matches the widget's rotation policy including `ThemeMotion.REDUCED`.
    private boolean moving(SpinnerWidget c) {
        return !c.isEffectivelyDisabled()
                && c.animationsEnabled()
                && c.theme().motion() != ThemeMotion.REDUCED
                && tokens(c).motion() != Material3MotionScheme.REDUCED;
    }

    /// Paints one round-ended section in control-local coordinates with exact `40dp` outer diameter.
    private void drawArc(SpinnerWidget c, Canvas canvas, Rect box, Path arc, Brush ink, float radius) {
        if (radius <= 0f) return;
        var transform = Affine.translate(box.centerX(), box.centerY()).multiply(Affine.scale(radius, radius));
        canvas.withTransform(transform, layer -> layer.strokePath(arc, Stroke.width(4f / radius).capRound(), ink));
    }

    /// Fans sections out from a common tail and gathers them at the head while the parent rotates.
    /// Combined with `Spinner`'s base rotation, the `2667ms` sweep cycle keeps motion smooth and balanced.
    @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            SpinnerWidget c, Rect bounds, float scale, long nowNanos) {
        if (!moving(c) || bounds.isEmpty()) {
            epoch = Long.MIN_VALUE;
            return List.of();
        }
        if (epoch == Long.MIN_VALUE) epoch = nowNanos;
        var local = new Rect(0, 0, bounds.width(), bounds.height());
        float radius = Math.min(local.width(), local.height()) / 2f - 2f;
        var colors = tokens(c).colors();
        var ink = Brush.solid(colors.primary());
        var easing = new CompositionCurve.CubicBezier(.4f, 0f, .2f, 1f);
        var layers = new ArrayList<CompositionSubLayer>();
        for (int i = 0; i < slots.size(); i++) {
            float angle = (float) Math.toRadians(54 + i * 18);
            var motion = new ScalarMotion.Keyframes(List.of(
                    new ScalarMotion.Keyframe(0f, 0f, easing),
                    new ScalarMotion.Keyframe(.5f, angle, easing),
                    new ScalarMotion.Keyframe(1f, (float) Math.TAU, easing)),
                    epoch, 2_666_666_666L, CompositionRepeat.LOOP);
            var rotation = MotionTransformTrack.rotation(slots.get(i).id(), motion, bounds.centerX(), bounds.centerY());
            layers.add(new CompositionSubLayer(i + 1, layer -> drawArc(c, layer, local, SECTION, ink, radius),
                    new CompositionBinding(rotation, null)));
        }
        return List.copyOf(layers);
    }
}
