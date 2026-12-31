package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.scene.tree.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import java.lang.foreign.MemorySegment;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Pixel parity for sampled layers, transformed ink and dependent lenses.
@NotNullByDefault
final class CompositionCPURenderTest {
    /// Clock easing shared by the test fixtures.
    private static final CompositionCurve LINEAR = new CompositionCurve.Linear();
    /// Single-threaded retained tile renderer.
    private final CPURenderer renderer = new CPURenderer();

    /// Draws into retained storage.
    private void draw(Scene scene, @Nullable EvaluatedPose pose, byte[] pixels, @Nullable DamageRegion damage) {
        renderer.render(scene, pose, RenderFixtures.target(MemorySegment.ofArray(pixels), 256, 128),
                SceneRenderResources.EMPTY, damage);
    }

    /// Off-center ink exposes incorrect pivot or matrix order.
    private static SceneNode ink() {
        return new DisplayListNode(1, new Point(0, 0), DisplayList.record(c ->
                c.fillRect(new Rect(32, 36, 24, 30), Brush.solid(Color.BLACK))));
    }

    /// White canvas with a stable logical extent.
    private static Scene scene(SceneNode root, CompositionTrackTable table) {
        return Scene.of(1, new Size(256, 128), 1, Color.WHITE, root, table);
    }

    /// Compares every transform variant combined with opacity to explicit static geometry.
    @Test void staticParity() {
        check(MotionTransformTrack.translation(1,
                new ScalarMotion.Tween(0, 30, 0, 10, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Tween(0, 10, 0, 10, LINEAR, CompositionRepeat.ONCE)),
                Affine.translate(15, 5));
        check(MotionTransformTrack.scale(1,
                new ScalarMotion.Tween(1, 2, 0, 10, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Tween(1, 3, 0, 10, LINEAR, CompositionRepeat.ONCE), 32, 36),
                new Affine(1.5f, 0, -16, 0, 2, -36));
        check(MotionTransformTrack.rotation(1,
                new ScalarMotion.Tween(0, 1, 0, 10, LINEAR, CompositionRepeat.ONCE), 64, 64),
                Affine.translate(64, 64).multiply(Affine.rotate(.5f)).multiply(Affine.translate(-64, -64)));
    }

    /// A following static draw must not inherit the borrowed sample.
    private void check(CompositionTrack track, Affine matrix) {
        var table = new CompositionTrackTable.Builder().add(track)
                .add(new MotionOpacityTrack(2,
                        new ScalarMotion.Tween(0, 1, 0, 10, LINEAR, CompositionRepeat.ONCE))).build();
        var actual = new byte[256 * 128 * 4];
        var expected = new byte[actual.length];
        draw(scene(new LayerNode(1, LayerSpec.opacity(1), new TransformNode(1, Affine.IDENTITY, ink(), 1), 2),
                table), EvaluatedPose.sample(table, 5), actual, null);
        draw(scene(new LayerNode(1, LayerSpec.opacity(.5f), new TransformNode(1, matrix, ink())),
                CompositionTrackTable.EMPTY), null, expected, null);
        assertArrayEquals(expected, actual);
    }

    /// A moving source crosses both the halo and interior of two different backdrop filters.
    @Test void partialGlassParity() {
        var table = new CompositionTrackTable.Builder().add(MotionTransformTrack.translation(1,
                new ScalarMotion.Tween(0, 144, 0, 12, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Constant(0))).build();
        var glass = new DisplayListNode(2, new Point(0, 0), DisplayList.record(c -> c.drawOpticalGlass(
                RoundedRect.of(72, 20, 50, 70, 8), OpticalGlassSpec.liquid(6, 3, 1, .2f, Color.TRANSPARENT))));
        var blur = new LayerNode(3, new LayerSpec(1, BlendMode.SRC_OVER, new Rect(140, 20, 56, 70), 8),
                new GroupNode(4, List.of()));
        var scene = scene(new GroupNode(5, List.of(new TransformNode(1, Affine.IDENTITY, ink(), 1), glass, blur)), table);
        var partial = new byte[256 * 128 * 4];
        var full = new byte[partial.length];
        var prior = EvaluatedPose.sample(table, 0);
        draw(scene, prior, partial, null);
        for (int time = 1; time <= 12; time++) {
            var next = EvaluatedPose.sample(table, time);
            var damage = SceneDamage.computeDamageRegion(scene, prior, scene, next);
            draw(scene, next, partial, damage);
            draw(scene, next, full, null);
            assertArrayEquals(full, partial, "Sample " + time);
            prior = next;
        }
    }
}
