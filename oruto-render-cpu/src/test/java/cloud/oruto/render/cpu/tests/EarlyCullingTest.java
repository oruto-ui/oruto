package cloud.oruto.render.cpu.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.base.resource.GlyphRun;
import cloud.oruto.render.cpu.*;
import cloud.oruto.scene.*;
import cloud.oruto.scene.tree.*;
import java.lang.foreign.MemorySegment;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static cloud.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Checks work skipped before resource lookup and compares partial output with full frames.
@NotNullByDefault
class EarlyCullingTest {
    /// An outline with tight logical bounds.
    private static final GlyphRun RUN = GlyphRun.of(FONT, 8, new int[]{1},
            new float[]{0}, new float[]{0}, new Rect(0, 0, 3, 7));

    /// A short damage rectangle still replaces every pixel of the enclosing tile.
    @Test
    void skipsDistantWork() {
        var list = DisplayList.record(c -> {
            c.drawGlyphRun(RUN, 1, 3, WHITE);
            c.drawGlyphRun(RUN, 59, 21, WHITE);
            c.drawGlyphRun(RUN, 80, 18, WHITE);
            c.drawImage(IMAGE, new Rect(1, 12, 9, 4));
        });
        var root = new GroupNode(1, List.of(
                new DisplayListNode(2, Point.ZERO, list),
                new DisplayListNode(3, new Point(0, 64), list),
                new ScrollNode(4, new Rect(0, 40, 64, 56), 0, 40,
                        new DisplayListNode(5, Point.ZERO, list))));
        var scene = Scene.of(1, new Size(96, 96), 1, Color.TRANSPARENT, root);
        int[] calls = new int[2];
        var resources = new RenderResources(id -> {
            calls[0]++;
            return null;
        }, (font, id, size, sink) -> {
            calls[1]++;
            return glyph(font, id, size, sink);
        });
        var renderer = new CpuRenderer();
        byte[] data = new byte[96 * 96 * 4];
        renderer.render(scene, target(MemorySegment.ofArray(data), 96, 96), resources, new Rect(32, 0, 1, 1));
        assertArrayEquals(new int[]{0, 1}, calls);
        assertEquals(255, alpha(data, 60, 22));
        assertEquals(0, alpha(data, 1, 4));
        assertEquals(0, alpha(data, 60, 86));
    }

    /// A clip on the tape can reject individual draws even when the whole list is visible.
    @Test
    void nestedClipsRestoreTheWorkArea() {
        var list = DisplayList.record(c -> {
            c.withClip(new Rect(0, 0, 20, 20), v -> {
                v.drawImage(IMAGE, new Rect(48, 0, 8, 8));
                v.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(0, 0, 5, 5), 0),
                        b -> b.drawGlyphRun(RUN, 14, 3, WHITE));
                v.drawGlyphRun(RUN, 14, 3, WHITE);
            });
            c.drawGlyphRun(RUN, 50, 3, WHITE);
        });
        int[] calls = new int[1];
        var resources = new RenderResources(id -> fail("clipped image resolved"), (font, id, size, sink) -> {
            calls[0]++;
            return glyph(font, id, size, sink);
        });
        byte[] data = new byte[96 * 96 * 4];
        new CpuRenderer().renderDisplayList(list, Color.TRANSPARENT, 1, target(MemorySegment.ofArray(data), 96, 96),
                resources);
        assertEquals(2, calls[0]);
        assertEquals(255, alpha(data, 15, 6));
        assertEquals(255, alpha(data, 51, 6));
    }

    /// A dynamic glyph can supply a backdrop filter absent from the recorded scene.
    @Test
    void retainsDynamicBackdropInputs() {
        var artwork = DisplayList.record(c -> c.withLayer(
                new LayerSpec(1, BlendMode.SRC_OVER, new Rect(0, 0, 10, 20), 12), v -> {}));
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(23, 0, 6, 20), WHITE);
            c.drawGlyphRun(RUN, 32, 0, WHITE);
        });
        var scene = Scene.of(1, new Size(96, 96), 1, Color.TRANSPARENT, new DisplayListNode(1, Point.ZERO, list));
        var resources = new RenderResources(id -> null, GlyphOutlineResolver.EMPTY,
                (font, id, size, foreground) -> artwork);
        var renderer = new CpuRenderer();
        byte[] expected = new byte[96 * 96 * 4], actual = new byte[expected.length];
        renderer.render(scene, target(MemorySegment.ofArray(expected), 96, 96), resources);
        renderer.render(scene, target(MemorySegment.ofArray(actual), 96, 96), resources, new Rect(32, 10, 1, 1));
        assertTrue(alpha(expected, 32, 10) > 0);
        assertEquals(alpha(expected, 32, 10), alpha(actual, 32, 10));
    }

    /// Logical offsets, scale and stroke outsets must be included during rejection.
    @Test
    void scaledDamage() {
        var scene = cards(2);
        var renderer = new CpuRenderer();
        byte[] expected = new byte[192 * 96 * 4], actual = new byte[expected.length];
        var resources = CpuRendererSceneTest.resources();
        renderer.render(scene, target(MemorySegment.ofArray(expected), 192, 96), resources);
        for (int x = 0; x < 96; x += 16) {
            for (int y = 0; y < 48; y += 16) {
                renderer.render(scene, target(MemorySegment.ofArray(actual), 192, 96), resources, new Rect(x, y, 1, 1));
            }
        }
        assertArrayEquals(expected, actual);
    }
}
