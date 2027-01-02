package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.lang.foreign.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies actual writes, including holes in caller-confined staging.
@NotNullByDefault
final class DirtyTileBitmapRenderTest {
    /// Test extent with a partial last tile.
    private static final int W = 645, H = 487;

    /// Builds a retained frame with two changes and an optional dependent blur.
    private static Scene scene(Color ink, boolean blur) {
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(25, 25, 6, 6), Brush.solid(ink));
            c.fillRect(new Rect(640, 480, 4, 4), Brush.solid(ink));
            if (blur) c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(32, 10, 200, 200), 8),
                    v -> v.fillRect(new Rect(32, 10, 200, 200), Brush.solid(Color.TRANSPARENT)));
        });
        return Scene.of(1, new Size(W, H), 1, Color.WHITE, new DisplayListNode(1, Point.ZERO, list));
    }

    /// Corner updates and propagated samples match a full rendering.
    @Test void corners() {
        var renderer = new CPURenderer(4);
        var damage = DamageRegion.of(List.of(new Rect(25, 25, 6, 6), new Rect(640, 480, 4, 4)));
        for (boolean blur : new boolean[]{false, true}) {
            var pixels = MemorySegment.ofArray(new byte[W * H * 4]);
            var full = MemorySegment.ofArray(new byte[W * H * 4]);
            var dst = RenderFixtures.target(pixels, W, H);
            var next = scene(Color.BLACK, blur);
            renderer.render(next, RenderFixtures.target(full, W, H));
            renderer.render(scene(Color.WHITE, blur), dst);
            renderer.render(next, dst, SceneRenderResources.EMPTY, damage);
            assertEquals(-1, pixels.mismatch(full));
            var stats = renderer.lastRenderStats();
            assertEquals(2, stats.damageRects());
            assertEquals(21 * 16, stats.totalTiles());
            assertTrue(stats.renderNanos() > 0);
            if (blur) assertTrue(stats.dirtyTiles() > 2 && stats.dirtyTiles() < 12);
            else {
                assertEquals(2, stats.dirtyTiles());
                assertEquals(List.of(new IntRect(0, 0, 32, 32), new IntRect(640, 480, 5, 7)),
                        renderer.lastRenderedPhysicalDamageRegion().rects());
            }
            renderer.render(next, dst, SceneRenderResources.EMPTY, DamageRegion.EMPTY);
            assertEquals(0, renderer.lastRenderStats().dirtyTiles());
            assertEquals(IntDamageRegion.EMPTY, renderer.lastRenderedPhysicalDamageRegion());
        }
    }

    /// More than 64 dirty tiles force parallel staging, with a large untouched hole and row padding.
    @Test void holes() {
        var damage = DamageRegion.of(List.of(new Rect(35, 37, 125, 410), new Rect(505, 40, 137, 410)));
        var renderer = new CPURenderer(4);
        try (var shared = Arena.ofShared(); var confined = Arena.ofConfined()) {
            for (var arena : new Arena[]{shared, confined}) for (var format : ScenePixelFormat.values()) {
                int stride = format.packedRowBytes(W) + 11;
                var pixels = arena.allocate((long) stride * H);
                var space = format == ScenePixelFormat.RGBA16_FLOAT ? ColorSpace.EXTENDED_LINEAR_SRGB : ColorSpace.SRGB;
                var dst = CPURenderTarget.of(pixels, W, H, stride, format, SceneAlphaMode.OPAQUE, space);
                renderer.render(scene(Color.WHITE, false), dst);
                pixels.fill((byte) 77);
                renderer.render(scene(Color.BLACK, false), dst, SceneRenderResources.EMPTY, damage);
                assertTrue(renderer.lastRenderStats().dirtyTiles() >= 64);
                long holeX = format.isSubByte()
                        ? 301L / format.requiredXAlignment()
                        : 301L * format.bytesPerPixel();
                long hitX = format.isSubByte()
                        ? 60L / format.requiredXAlignment()
                        : 60L * format.bytesPerPixel();
                for (int y = 0; y < H; y++) {
                    assertEquals(77, pixels.get(ValueLayout.JAVA_BYTE, (long) y * stride + holeX));
                    assertEquals(77, pixels.get(ValueLayout.JAVA_BYTE, (long) (y + 1) * stride - 1));
                }
                if (format == ScenePixelFormat.RGBA16_FLOAT) {
                    assertEquals(Float.floatToFloat16(1f), pixels.get(
                            ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(java.nio.ByteOrder.LITTLE_ENDIAN),
                            90L * stride + hitX));
                } else {
                    assertEquals(-1, pixels.get(ValueLayout.JAVA_BYTE, 90L * stride + hitX));
                }
            }
        }
    }
}
