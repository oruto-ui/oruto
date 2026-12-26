package org.glavo.oruto.render.cpu.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Validates snapshots, sample dependencies and shared-edge ownership.
@NotNullByDefault
class TriangleMeshAndGlassSceneTest {
    /// Every pixel belongs to exactly one triangle even on the shared diagonal.
    @Test void quad() {
        float[] xy = {0,0,96,0,96,96,0,96};
        int[] ids = {0,1,2,3,2,0};
        var mesh = TriangleMesh.of(xy, null, null, ids, null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 0.5f);
        xy[0] = 100;
        ids[0] = 99;
        assertEquals(new Rect(0,0,96,96), mesh.bounds());
        assertThrows(IllegalArgumentException.class, () -> TriangleMesh.of(xy, null, null, ids, null,
                ImageSampling.LINEAR, BlendMode.SRC_OVER, 1));
        var pixels = RenderFixtures.render(DisplayList.record(c -> c.drawTriangleMesh(mesh)));
        for (int i = 3; i < pixels.length; i += 4) assertEquals(128, pixels[i]&255);
    }

    /// Non-source-over operators sample the same small source buffer across tile boundaries.
    @Test void coloredGrid() {
        var mesh = TriangleMesh.of(new float[]{0, 0, 96, 0, 96, 96, 0, 96}, null,
                new int[]{0xff0000ff, 0xff00ff00, 0xff00ff00, 0xff0000ff}, new int[]{0, 1, 2, 0, 2, 3},
                null, ImageSampling.LINEAR, BlendMode.MULTIPLY, 1);
        var pixels = RenderFixtures.render(DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, 96, 96), Brush.solid(Color.WHITE));
            c.withClip(new Rect(4, 4, 85, 85), v -> v.drawTriangleMesh(mesh));
        }));
        for (int y = 4; y < 89; y++) {
            for (int x = 4; x < 89; x++) {
                int p = (y * 96 + x) * 4;
                assertEquals(Math.round(255 * (95.5 - x) / 96), pixels[p] & 255, 1);
                assertEquals(Math.round(255 * (x + 0.5) / 96), pixels[p + 1] & 255, 1);
                assertEquals(0, pixels[p + 2] & 255);
                assertEquals(255, pixels[p + 3] & 255);
            }
        }
    }

    /// Dense and sparse index sets can share a frame without mixing transforms or colors.
    @Test void meshOffsets() {
        var sparse = TriangleMesh.of(new float[]{0, 0, 1, 1, 32, 0, 42, 8, 0, 32}, null,
                new int[]{-1, 0, -1, 0, -1}, new int[]{0, 2, 4}, null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 1);
        var shared = TriangleMesh.of(new float[]{0, 0, 32, 0, 32, 32, 0, 32}, null,
                new int[]{0xff0000ff, 0xff0000ff, 0xff0000ff, 0xff0000ff}, new int[]{0, 1, 2, 0, 2, 3},
                null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 1);
        var pixels = RenderFixtures.render(DisplayList.record(c -> {
            c.drawTriangleMesh(sparse);
            c.withTransform(Affine.translate(32, 0), v -> v.drawTriangleMesh(shared));
            c.withTransform(Affine.translate(64, 0), v -> v.drawTriangleMesh(sparse));
        }));
        for (int x = 0; x < 96; x++) {
            int p = (96 + x) * 4;
            boolean center = x >= 32 && x < 64;
            int expected = center || x % 32 < 30 ? 255 : 0;
            assertEquals(expected, pixels[p] & 255);
            assertEquals(center ? 0 : expected, pixels[p + 1] & 255);
            assertEquals(expected, pixels[p + 3] & 255);
        }
    }

    /// A shared filter region visits each translucent triangle once, in submission order.
    @Test void overlappingFaces() {
        float @Unmodifiable [] xy = {0, 0, 96, 0, 48, 96, 0, 96, 48, 0, 96, 96};
        int @Unmodifiable [] colors = {0xff0000ff, 0xff0000ff, 0xff0000ff, 0xffff0000, 0xffff0000, 0xffff0000};
        var both = TriangleMesh.of(xy, null, colors, new int[]{0, 1, 2, 3, 4, 5}, null,
                ImageSampling.NEAREST, BlendMode.SRC_OVER, 0.5f);
        var list = DisplayList.record(c -> {
            c.withClip(new Rect(2, 2, 92, 92), v -> v.drawTriangleMesh(both));
            c.withLayer(new LayerSpec(1, BlendMode.DST_OVER, null, 4), v -> {});
        });
        var pixels = RenderFixtures.render(list);
        int p = (48 * 96 + 48) * 4;
        // Both colors are locally constant inside the blur footprint.
        assertEquals(85, pixels[p] & 255, 1);
        assertEquals(170, pixels[p + 2] & 255, 1);
        assertEquals(239, pixels[p + 3] & 255, 1);
    }

    /// Records the texture and all pixels needed by a displaced sample.
    @Test void dependencies() {
        var id = new ImageResourceId(42);
        var list = DisplayList.record(c -> c.drawTriangleMesh(TriangleMesh.of(new float[]{0,0,40,0,0,40},
                new float[]{0,0,1,0,0,1}, null, new int[]{0,1,2}, id, ImageSampling.LINEAR, BlendMode.SRC_OVER, 1)));
        assertTrue(list.imageDependencies().contains(id));
        var lens = DisplayList.record(c -> c.drawOpticalGlass(RoundedRect.of(20,20,40,40,5),
                OpticalGlassSpec.liquid(4,5,1,0.5f,Color.TRANSPARENT)));
        var empty = Scene.of(1,new Size(96,96),1,Color.BLACK,new DisplayListNode(1,Point.ZERO,DisplayList.record(c -> {})));
        var scene = Scene.of(2,new Size(96,96),1,Color.BLACK,new DisplayListNode(1,Point.ZERO,lens));
        assertEquals(new Rect(10,10,60,60), SceneDamage.computeDamage(empty,scene));
        var background = new DisplayListNode(2, Point.ZERO, DisplayList.record(c ->
                c.fillRect(new Rect(14,32,3,4), Brush.solid(Color.WHITE))));
        var before = Scene.of(3,new Size(96,96),1,Color.BLACK,new GroupNode(3,java.util.List.of(scene.root())));
        var after = Scene.of(4,new Size(96,96),1,Color.BLACK,new GroupNode(3,java.util.List.of(background,scene.root())));
        assertEquals(new Rect(10,10,60,60), SceneDamage.computeDamage(before,after));
        assertThrows(IllegalArgumentException.class, () -> OpticalGlassSpec.frosted(Float.NaN,Color.WHITE));
    }
}
