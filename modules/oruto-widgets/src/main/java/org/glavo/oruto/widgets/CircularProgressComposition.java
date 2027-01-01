package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Reusable GPU-compositor fan-out sweep animation builder for indeterminate circular progress skins.
@NotNullByDefault
public final class CircularProgressComposition {
    /// Default Material-style smooth easing curve for variable sweep arcs.
    private static final CompositionCurve.CubicBezier DEFAULT_EASE = new CompositionCurve.CubicBezier(0.4f, 0f, 0.2f, 1f);

    /// Overlapping unit-radius arc slice painted per compositor sub-layer.
    private final Path section;
    /// Stable compositor transform slots allocated once per skin instance.
    private final @Unmodifiable List<CompositionSlot> slots;
    /// Mid-cycle angular fan-out start in degrees.
    private final float startAngleDeg;
    /// Per-layer mid-cycle angular step in degrees.
    private final float stepAngleDeg;
    /// Full sweep period in nanoseconds.
    private final long durationNanos;
    /// Common animation origin retained across commits while actively spinning.
    private long epoch = Long.MIN_VALUE;

    /// Creates a reusable sweep builder with explicit slice geometry, slot count, fan angles, and cycle duration.
    public CircularProgressComposition(
            double sectionSweepRad,
            int slotCount,
            float startAngleDeg,
            float stepAngleDeg,
            long durationNanos
    ) {
        if (slotCount <= 0) throw new IllegalArgumentException("slotCount must be > 0");
        if (durationNanos <= 0L) throw new IllegalArgumentException("durationNanos must be > 0");
        this.section = ProgressRingWidget.buildArcPath(0, sectionSweepRad, 6);
        this.slots = IntStream.range(0, slotCount).mapToObj(_ -> CompositionSlot.allocate()).toList();
        this.startAngleDeg = startAngleDeg;
        this.stepAngleDeg = stepAngleDeg;
        this.durationNanos = durationNanos;
    }

    /// Creates the Material Design 3 indeterminate circular sweep configuration (`15` slots, `2667ms`).
    public static CircularProgressComposition material3() {
        return new CircularProgressComposition(Math.PI / 10, 15, 54f, 18f, 2_666_666_666L);
    }

    /// Creates the Fluent 2 indeterminate circular sweep configuration (`12` slots, `2000ms`).
    public static CircularProgressComposition fluent2() {
        return new CircularProgressComposition(Math.PI / 9, 12, 30f, 20f, 2_000_000_000L);
    }

    /// Paints a round-capped unit-radius arc scaled and centered inside {@code box}.
    public static void drawArc(Canvas canvas, Rect box, Path arc, Brush ink, float radius, float stroke) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(arc, "arc");
        Objects.requireNonNull(ink, "ink");
        if (radius <= 0f) return;
        var transform = Affine.translate(box.centerX(), box.centerY()).multiply(Affine.scale(radius, radius));
        canvas.withTransform(transform, layer -> layer.strokePath(arc, Stroke.width(stroke / radius).capRound(), ink));
    }

    /// Resets the shared cycle epoch so the next active frame starts cleanly from zero.
    public void reset() {
        epoch = Long.MIN_VALUE;
    }

    /// Builds looping compositor transform sub-layers when {@code active} is true; returns an empty list otherwise.
    public @Unmodifiable List<CompositionSubLayer> buildLayers(
            boolean active,
            Rect bounds,
            float radius,
            float stroke,
            Brush ink,
            long nowNanos
    ) {
        if (!active || bounds.isEmpty() || radius <= 0f) {
            epoch = Long.MIN_VALUE;
            return List.of();
        }
        if (epoch == Long.MIN_VALUE) epoch = nowNanos;
        var local = new Rect(0f, 0f, bounds.width(), bounds.height());
        var layers = new ArrayList<CompositionSubLayer>(slots.size());
        for (int i = 0; i < slots.size(); i++) {
            float targetAngle = (float) Math.toRadians(startAngleDeg + i * stepAngleDeg);
            var motion = new ScalarMotion.Keyframes(List.of(
                    new ScalarMotion.Keyframe(0f, 0f, DEFAULT_EASE),
                    new ScalarMotion.Keyframe(0.5f, targetAngle, DEFAULT_EASE),
                    new ScalarMotion.Keyframe(1f, (float) Math.TAU, DEFAULT_EASE)),
                    epoch, durationNanos, CompositionRepeat.LOOP);
            var rotation = MotionTransformTrack.rotation(slots.get(i).id(), motion, bounds.centerX(), bounds.centerY());
            layers.add(new CompositionSubLayer(i + 1,
                    canvas -> drawArc(canvas, local, section, ink, radius, stroke),
                    new CompositionBinding(rotation, null)));
        }
        return List.copyOf(layers);
    }
}
