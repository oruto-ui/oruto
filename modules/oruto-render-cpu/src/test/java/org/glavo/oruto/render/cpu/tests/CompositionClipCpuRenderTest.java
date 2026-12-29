package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.CpuRenderer;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.scene.tree.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import java.lang.foreign.MemorySegment;

import static org.junit.jupiter.api.Assertions.*;

/// Pixel parity between partial animated clip rendering and independent full static frames.
@NotNullByDefault
final class CompositionClipCpuRenderTest {
    /// Reuses the same tile renderer across successive frames.
    private final CpuRenderer renderer = new CpuRenderer();
    /// Ink extends beyond all four edges of the clip.
    private static final SceneNode INK = new DisplayListNode(2, new Point(0, 0), DisplayList.record(c ->
            c.fillRect(new Rect(0, 0, 256, 128), Brush.solid(Color.BLACK))));

    /// Renders a full or damaged frame on a white background.
    private void draw(Scene scene, @Nullable EvaluatedPose pose, byte[] pixels, @Nullable DamageRegion damage) {
        renderer.render(scene, pose, RenderFixtures.target(MemorySegment.ofArray(pixels), 256, 128),
                SceneRenderResources.EMPTY, damage);
    }

    /// Uses exact fractions so the reference geometry can be computed directly.
    private static ScalarMotion tween(float from, float to) {
        return new ScalarMotion.Tween(from, to, 0, 8, new CompositionCurve.Linear(), CompositionRepeat.ONCE);
    }

    /// Moving square corners, rounded corners and changes to the radius alone.
    @Test void partialRender() {
        check(16, 0);
        check(16, 32);
        check(0, 32);
    }

    /// Tests fractional edges and radii larger than the available height.
    private void check(int step, int endRadius) {
        var table = new CompositionTrackTable.Builder().add(new MotionClipTrack(1,
                tween(8.25f, 8.25f + step * 8), new ScalarMotion.Constant(20.5f),
                tween(80.25f, 80.25f + step * 8), new ScalarMotion.Constant(68.5f), tween(0, endRadius))).build();
        var size = new Size(256, 128);
        var scene = Scene.of(1, size, 1, Color.WHITE, new ClipNode(1, new RectClip(Rect.EMPTY), INK, 1), table);
        var partial = new byte[256 * 128 * 4];
        var full = new byte[partial.length];
        var prior = EvaluatedPose.sample(table, 0);
        draw(scene, prior, partial, null);
        for (int time = 1; time <= 8; time++) {
            var next = EvaluatedPose.sample(table, time);
            var damage = SceneDamage.computeDamageRegion(scene, prior, scene, next);
            draw(scene, next, partial, damage);
            var bounds = new Rect(8.25f + step * time, 20.5f, 72, 48);
            int radius = endRadius * time / 8;
            ClipShape shape = radius == 0 ? new RectClip(bounds)
                    : new RoundedRectClip(RoundedRect.of(bounds, CornerRadii.all(radius)));
            var reference = Scene.of(1, size, 1, Color.WHITE, new ClipNode(1, shape, INK));
            draw(reference, null, full, null);
            assertArrayEquals(full, partial, "Sample " + time + " with radius " + radius);
            prior = next;
        }
    }
}
