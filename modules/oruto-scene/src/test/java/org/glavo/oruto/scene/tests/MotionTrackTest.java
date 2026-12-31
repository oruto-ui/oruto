package org.glavo.oruto.scene.tests;

import com.sun.management.ThreadMXBean;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.scene.composition.ScalarMotion.*;
import org.glavo.oruto.scene.sync.SceneDeltaEngine;
import org.glavo.oruto.scene.sync.ScenePatchOp;
import org.glavo.oruto.scene.tree.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.lang.management.ManagementFactory;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Independent composition channels share one slot per decorator.
@NotNullByDefault
final class MotionTrackTest {
    /// Constant speed for exact midpoints.
    private static final CompositionCurve LINEAR = new CompositionCurve.Linear();

    /// Builds equivalent descriptors on each call, including a cyclic keyframe channel.
    private static CompositionTrackTable motions(float target) {
        var alpha = new Keyframes(List.of(new Keyframe(0, .1f, LINEAR),
                new Keyframe(.25f, 1.2f, CompositionCurve.CubicBezier.EASE),
                new Keyframe(1, -.1f, LINEAR)), 0, 100_000_000, CompositionRepeat.PING_PONG);
        var transform = MotionTransformTrack.identity(1, 4, 5)
                .withTranslateX(new Spring(0, target, 5, 0, CompositionSpring.BOUNCY))
                .withTranslateY(new Spring(0, 20, 0, 0, CompositionSpring.SMOOTH))
                .withScale(new Constant(2), new Constant(3))
                .withRotation(new Tween(0, (float) (Math.PI / 2), 0, 80_000_000, LINEAR, CompositionRepeat.ONCE));
        return new CompositionTrackTable.Builder().add(new MotionOpacityTrack(2, alpha)).add(transform).build();
    }

    /// The pivot itself moves by the translation alone, even under nonuniform scale.
    @Test void combinedMatrix() {
        var table = motions(10);
        var pose = EvaluatedPose.sample(table, 30_000_000_000L);
        assertTrue(pose.isTransform(0));
        assertTrue(pose.isOpacity(1));
        assertEquals(0, pose.m00(0), 1e-6);
        assertEquals(-3, pose.m01(0), 1e-6);
        assertEquals(29, pose.m02(0), 1e-5);
        assertEquals(2, pose.m10(0), 1e-6);
        assertEquals(0, pose.m11(0), 1e-6);
        assertEquals(17, pose.m12(0), 1e-5);
        assertTrue(pose.settled(0));
        assertFalse(pose.settled(1));
        assertTrue(pose.hasActiveAnimations());
        assertEquals(1, EvaluatedPose.sample(table, 25_000_000).opacity(1));
        assertEquals(0, EvaluatedPose.sample(table, 100_000_000).opacity(1));
        var endpoints = EvaluatedPose.sampleEndpoints(table);
        assertTrue(endpoints.valuesEqual(pose));
        assertEquals(.1f, endpoints.opacity(1));
        assertTrue(endpoints.settled(1));
        assertFalse(endpoints.hasActiveAnimations());
    }

    /// Timing and repeat decisions are per channel, even for a start near clock overflow.
    @Test void endpoints() {
        var x = new Tween(2, 3, 0, 10, LINEAR, CompositionRepeat.LOOP);
        var y = new Tween(5, 7, Long.MAX_VALUE, 20, LINEAR, CompositionRepeat.ONCE);
        var alpha = new Keyframes(List.of(new Keyframe(0, 0, LINEAR), new Keyframe(1, .75f, LINEAR)),
                Long.MAX_VALUE, 30, CompositionRepeat.ONCE);
        var table = new CompositionTrackTable.Builder()
                .add(MotionTransformTrack.translation(1, x, y))
                .add(new MotionOpacityTrack(2, alpha))
                .add(new MotionOpacityTrack(3, new Tween(0, .25f, Long.MAX_VALUE, 50, LINEAR, CompositionRepeat.ONCE)))
                .add(MotionTransformTrack.translation(4,
                        new Tween(8, 3, 0, 5, LINEAR, CompositionRepeat.PING_PONG),
                        new Tween(9, 4, 0, 5, LINEAR, CompositionRepeat.PING_PONG))).build();
        var pose = EvaluatedPose.sampleEndpoints(table);
        assertEquals(2, pose.m02(0));
        assertEquals(7, pose.m12(0));
        assertEquals(.75f, pose.opacity(1));
        assertEquals(.25f, pose.opacity(2));
        assertEquals(8, pose.m02(3));
        assertEquals(9, pose.m12(3));
        assertFalse(pose.hasActiveAnimations());
        assertSame(EvaluatedPose.EMPTY, EvaluatedPose.sampleEndpoints(CompositionTrackTable.EMPTY));
    }

    /// Channel replacement leaves sibling motion descriptors intact.
    @Test void replacement() {
        var identity = MotionTransformTrack.identity(1, 4, 5);
        var spring = new Spring(1, 3, 0, 0, CompositionSpring.SNAPPY);
        var scale = MotionTransformTrack.scale(1, spring, spring, 4, 5);
        var spin = MotionTransformTrack.rotation(1, spring, 4, 5);
        assertTrue(identity.isConstant());
        assertEquals(identity.withScale(spring, spring), scale);
        assertEquals(identity.withRotation(spring), spin);
        assertTrue(scale.isActiveAt(0));
        assertTrue(spin.isActiveAt(0));
        assertFalse(spin.isConstant());
        assertSame(spring, spin.withPivot(8, 2).withTranslateX(spring).rotationRadians());
        assertThrows(IllegalArgumentException.class, () -> identity.withPivot(Float.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> MotionTransformTrack.identity(0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new MotionOpacityTrack(0, spring));
    }

    /// The retained tree needs only a table patch when a channel changes target.
    @Test void delta() {
        var leaf = new DisplayListNode(3, new Point(0, 0), DisplayList.record(c ->
                c.fillRect(new Rect(0, 0, 4, 4), Brush.solid(Color.BLACK))));
        var node = new TransformNode(3, Affine.IDENTITY, new LayerNode(3, LayerSpec.opacity(1), leaf, 2), 1);
        var size = new Size(80, 80);
        var first = Scene.of(1, size, 1, Color.WHITE, node, motions(4));
        var second = Scene.of(2, size, 1, Color.WHITE, node, motions(10));
        var delta = SceneDeltaEngine.diff(1, first, second, List.of());
        assertEquals(1, delta.operations().size());
        assertInstanceOf(ScenePatchOp.UpdateCompositionTracks.class, delta.operations().getFirst());
        var result = SceneDeltaEngine.apply(first, delta);
        assertSame(node, result.root());
        assertEquals(motions(10), result.compositionTracks());
        var equivalent = Scene.of(3, size, 1, Color.WHITE, node, motions(10));
        assertTrue(SceneDeltaEngine.diff(1, result, equivalent, List.of()).operations().isEmpty());
    }

    /// Publication never exposes arrays borrowed by a subsequent render tick.
    @Test void immutableCopy() {
        var workspace = new EvaluatedPose.Workspace();
        var table = motions(10);
        var original = workspace.sample(table, 45_000_000);
        var snapshot = original.copyImmutable();
        assertSame(original, workspace.sample(table, 100_000_000));
        assertFalse(snapshot.valuesEqual(original));
        assertTrue(snapshot.valuesEqual(EvaluatedPose.sample(table, 45_000_000)));
        assertTrue(snapshot.hasActiveAnimations());
        assertFalse(snapshot.settled(0));
        assertSame(EvaluatedPose.EMPTY, EvaluatedPose.EMPTY.copyImmutable());
    }

    /// Exercises identical sample times and code paths during warmup and measurement.
    private static double sampleMany(EvaluatedPose.Workspace workspace, CompositionTrackTable table) {
        double checksum = 0;
        for (int i = 0; i < 10_000; i++) {
            var pose = workspace.sample(table, i * 20_000L);
            checksum += pose.m02(0) + pose.m12(0) + pose.opacity(1);
        }
        return checksum;
    }

    /// A warmed workspace can sample springs, keyframes and a tween without heap traffic.
    @Test void zeroAllocation() {
        var counter = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        assertTrue(counter.isThreadAllocatedMemorySupported());
        if (!counter.isThreadAllocatedMemoryEnabled()) counter.setThreadAllocatedMemoryEnabled(true);
        assertTrue(counter.getCurrentThreadAllocatedBytes() >= 0);
        var table = motions(10);
        var workspace = new EvaluatedPose.Workspace();
        double expected = sampleMany(workspace, table);
        for (int i = 0; i < 3; i++) assertEquals(expected, sampleMany(workspace, table));
        long before = counter.getCurrentThreadAllocatedBytes();
        double actual = sampleMany(workspace, table);
        long bytes = counter.getCurrentThreadAllocatedBytes() - before;
        assertEquals(0L, bytes);
        assertEquals(expected, actual);
        assertEquals(motions(10), table);
    }
}
