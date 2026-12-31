package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.scene.sync.SceneDeltaEngine;
import org.glavo.oruto.scene.tree.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Checks sampling, delta fidelity and world-space damage independently of a renderer.
@NotNullByDefault
final class CompositionAnimationSceneTest {
    /// Constant speed for exact sample positions.
    private static final CompositionCurve LINEAR = new CompositionCurve.Linear();

    /// Moves ten pixels over ten clock units.
    private static MotionTransformTrack move(long slot, CompositionRepeat repeat) {
        return MotionTransformTrack.translation(slot,
                new ScalarMotion.Tween(0, 10, 5, 10, LINEAR, repeat),
                new ScalarMotion.Constant(0));
    }

    /// Validates curve domains, time boundaries and final delivery.
    @Test void curvesAndRepeats() {
        assertEquals(0, LINEAR.sample(-1));
        assertEquals(1, LINEAR.sample(2));
        assertEquals(.25f, new CompositionCurve.Step(4, true).sample(0));
        assertEquals(.5f, new CompositionCurve.Step(4, false).sample(.7f));
        assertEquals(.5f, CompositionCurve.CubicBezier.EASE_IN_OUT.sample(.5f), .00001f);
        assertEquals(.8024f, CompositionCurve.CubicBezier.EASE.sample(.5f), .0001f);
        assertThrows(IllegalArgumentException.class, () -> new CompositionCurve.CubicBezier(2, 0, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new CompositionCurve.Step(0, true));
        assertThrows(IllegalArgumentException.class, () -> new CompositionSlot(0));
        var once = move(1, CompositionRepeat.ONCE);
        assertEquals(0f, once.translateX().sample(1));
        assertEquals(10f, once.translateX().sample(15));
        assertFalse(once.isActiveAt(15));
        assertEquals(0f, move(1, CompositionRepeat.LOOP).translateX().sample(15));
        assertEquals(7f, move(1, CompositionRepeat.PING_PONG).translateX().sample(18), .0001f);
        assertEquals(3f, move(1, CompositionRepeat.PING_PONG).translateX().sample(28), .0001f);
    }

    /// Same-ID decorators retain independent slots, including through coalesced updates.
    @Test void samplesAndPatches() {
        var builder = new CompositionTrackTable.Builder();
        var table = builder.add(new MotionOpacityTrack(2,
                        new ScalarMotion.Tween(0, 2, 5, 10, LINEAR, CompositionRepeat.ONCE)))
                .add(move(1, CompositionRepeat.ONCE)).build();
        assertThrows(IllegalArgumentException.class, () -> builder.add(move(1, CompositionRepeat.LOOP)).build());
        var first = EvaluatedPose.sample(table, 8);
        var last = EvaluatedPose.sample(table, 15);
        assertTrue(first.hasActiveAnimations());
        assertFalse(last.hasActiveAnimations());
        assertTrue(last.settled(0));
        assertEquals(1, last.opacity(1));
        assertTrue(last.valuesEqual(EvaluatedPose.sample(table, 100)));
        var layer = new LayerNode(3, LayerSpec.opacity(1), leaf(), 2);
        var node = new TransformNode(3, Affine.IDENTITY, layer, 1);
        assertEquals(.6f, layer.effectiveOpacity(first), .0001f);
        assertEquals(3, node.effectiveTransform(first).m02());
        assertEquals(10, node.localBounds(last).x());
        var a = scene(1, leaf(), CompositionTrackTable.EMPTY);
        var b = scene(2, new TransformNode(3, Affine.IDENTITY, leaf(), 9),
                new CompositionTrackTable.Builder().add(move(9, CompositionRepeat.LOOP)).build());
        var c = scene(3, node, table);
        var delta = SceneDeltaEngine.coalesce(SceneDeltaEngine.diff(1, a, b, List.of()),
                SceneDeltaEngine.diff(1, b, c, List.of()));
        var result = SceneDeltaEngine.apply(a, delta);
        assertEquals(node, result.root());
        assertEquals(table, result.compositionTracks());
        assertEquals(move(1, CompositionRepeat.ONCE), result.compositionTracks().find(1));
    }

    /// Simple bounded ink.
    private static SceneNode leaf() {
        return new DisplayListNode(3, new Point(0, 0), DisplayList.record(c ->
                c.fillRect(new Rect(0, 0, 4, 4), Brush.solid(Color.BLACK))));
    }

    /// Uses a stable viewport.
    private static Scene scene(long version, SceneNode node, CompositionTrackTable tracks) {
        return Scene.of(version, new Size(160, 80), 1, Color.WHITE, node, tracks);
    }

    /// Both source and destination are clipped in world space, even with a reused root.
    @Test void damage() {
        var table = new CompositionTrackTable.Builder().add(move(1, CompositionRepeat.ONCE)).build();
        var a = EvaluatedPose.sample(table, 5);
        var b = EvaluatedPose.sample(table, 15);
        var moving = new TransformNode(3, Affine.IDENTITY, leaf(), 1);
        var parent = new TransformNode(3, Affine.translate(20, 10),
                new ClipNode(3, new RectClip(new Rect(2, 0, 10, 6)), moving));
        var scene = scene(1, parent, table);
        var region = SceneDamage.computeDamageRegion(scene, a, scene, b);
        assertEquals(new Rect(22, 10, 10, 4), region.bounds());
        assertFalse(region.intersects(new Rect(25, 10, 3, 4)));
        assertTrue(SceneDamage.computeDamageRegion(scene, b, scene, EvaluatedPose.sample(table, 80)).isEmpty());
        var next = scene(2, new TransformNode(3, parent.transform(), parent.child()), table);
        assertEquals(region.bounds(), SceneDamage.computeDamageRegion(scene, a, next, b).bounds());
        var panel = new LayerNode(4, new LayerSpec(1, BlendMode.SRC_OVER, new Rect(16, 0, 40, 30), 4), leaf());
        var glass = scene(3, new GroupNode(9, List.of(moving, panel)), table);
        assertEquals(56, SceneDamage.computeDamageRegion(glass, a, glass, b).bounds().maxX());
    }
}
