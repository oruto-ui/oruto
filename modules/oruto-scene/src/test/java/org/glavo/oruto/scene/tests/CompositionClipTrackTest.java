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

/// Sampled clip geometry, damage and shallow scene patches.
@NotNullByDefault
final class CompositionClipTrackTest {
    /// Stable child with a smaller painted area than the viewport.
    private static final SceneNode INK = new DisplayListNode(2, new Point(0, 0), DisplayList.record(c ->
            c.fillRect(new Rect(0, 0, 64, 40), Brush.solid(Color.BLACK))));
    /// An empty static clip makes accidental fallback visible.
    private static final ClipNode CLIP = new ClipNode(1, new RectClip(Rect.EMPTY), INK, 1);

    /// Linear motion over ten time units.
    private static ScalarMotion tween(float from, float to) {
        return new ScalarMotion.Tween(from, to, 0, 10, new CompositionCurve.Linear(), CompositionRepeat.ONCE);
    }

    /// Moves the clip while varying all five channels.
    private static CompositionTrackTable tracks() {
        return new CompositionTrackTable.Builder().add(new MotionClipTrack(1, tween(0, 40), tween(4, 8),
                tween(12, 68), tween(16, 24), tween(-2, 6))).build();
    }

    /// Workspace reuse must not alter published samples or endpoint geometry.
    @Test void sampledGeometry() {
        var table = tracks();
        var track = assertInstanceOf(MotionClipTrack.class, table.find(1));
        assertTrue(track.isClipTrack());
        assertFalse(track.isTransformTrack());
        assertFalse(track.isConstant());
        var workspace = new EvaluatedPose.Workspace();
        var first = workspace.sample(table, 0).copyImmutable();
        var mid = workspace.sample(table, 5);
        assertTrue(mid.isClip(0));
        assertTrue(mid.hasActiveAnimations());
        assertTrue(mid.hasSlotChanged(1, first));
        assertEquals(new RectClip(new Rect(0, 4, 12, 12)), CLIP.effectiveClip(first));
        assertEquals(new RoundedRectClip(RoundedRect.of(20, 6, 20, 14, 2)), CLIP.effectiveClip(mid));
        assertEquals(CLIP.effectiveClip(mid).bounds(), CLIP.effectiveClipBounds(mid));
        var end = EvaluatedPose.sampleEndpoints(table);
        assertTrue(end.settled(0));
        assertTrue(end.valuesEqual(workspace.sample(table, 10)));
        assertEquals(new Rect(40, 8, 24, 16), CLIP.localBounds(end));
        assertSame(CLIP.clip(), CLIP.effectiveClip(EvaluatedPose.EMPTY));
        assertEquals(Rect.EMPTY, CLIP.localBounds());
    }

    /// Crossed edges collapse, and a reused slot of another kind restores the static clip.
    @Test void collapsedAndMissingClips() {
        var low = new ScalarMotion.Constant(-10);
        var high = new ScalarMotion.Constant(-2);
        var track = new MotionClipTrack(1, high, high, low, low, low);
        assertTrue(track.isConstant());
        var pose = EvaluatedPose.sample(new CompositionTrackTable.Builder().add(track).build(), 0);
        assertEquals(new RectClip(new Rect(-2, -2, 0, 0)), CLIP.effectiveClip(pose));
        var other = EvaluatedPose.sample(new CompositionTrackTable.Builder()
                .add(new MotionOpacityTrack(1, high)).build(), 0);
        assertSame(CLIP.clip(), CLIP.effectiveClip(other));
        assertTrue(other.hasSlotChanged(1, pose));
        assertThrows(IllegalArgumentException.class, () -> new MotionClipTrack(0, low, low, low, low, low));
        assertThrows(IllegalArgumentException.class, () -> new ClipNode(1, CLIP.clip(), INK, -1));
    }

    /// Disjoint clip extents invalidate only old and new ink, plus dependent filtered regions.
    @Test void clippedDamageAndBackdrop() {
        var table = tracks();
        var before = EvaluatedPose.sample(table, 0);
        var after = EvaluatedPose.sampleEndpoints(table);
        var size = new Size(100, 64);
        var scene = Scene.of(1, size, 1, Color.WHITE, CLIP, table);
        var damage = SceneDamage.computeDamageRegion(scene, before, scene, after);
        assertEquals(new Rect(0, 4, 64, 20), damage.bounds());
        assertFalse(damage.intersects(new Rect(18, 6, 18, 10)));
        assertTrue(SceneDamage.computeDamageRegion(scene, after, scene, after.copyImmutable()).isEmpty());

        var blur = new LayerNode(3, new LayerSpec(1, BlendMode.SRC_OVER, new Rect(66, 8, 32, 16), 4),
                new GroupNode(4, List.of()));
        var filtered = new ClipNode(5, CLIP.clip(), blur, 2);
        var zero = new ScalarMotion.Constant(0);
        var both = new CompositionTrackTable.Builder().add(table.tracks().getFirst())
                .add(new MotionClipTrack(2, zero, zero, new ScalarMotion.Constant(84),
                        new ScalarMotion.Constant(32), zero)).build();
        var group = Scene.of(2, size, 1, Color.WHITE, new GroupNode(6, List.of(CLIP, filtered)), both);
        var dirty = SceneDamage.computeDamageRegion(group, EvaluatedPose.sample(both, 0),
                group, EvaluatedPose.sampleEndpoints(both));
        assertEquals(84, dirty.bounds().maxX());
    }

    /// Switching a static decorator to a bound one must update both the node and its tracks.
    @Test void patchRoundTrip() {
        var size = new Size(100, 64);
        var a = Scene.of(1, size, 1, Color.WHITE, new ClipNode(1, CLIP.clip(), INK), CompositionTrackTable.EMPTY);
        var b = Scene.of(2, size, 1, Color.WHITE, CLIP, tracks());
        var result = SceneDeltaEngine.apply(a, SceneDeltaEngine.diff(1, a, b, List.of()));
        assertEquals(CLIP, result.root());
        assertEquals(b.compositionTracks(), result.compositionTracks());
    }
}
