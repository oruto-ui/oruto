package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Checks channel order, grid fitting and scalar coverage on translucent destinations.
@NotNullByDefault
final class DualSourceLcdRenderTest {
    /// Emits a vertical stem with fractional top and bottom edges.
    private static boolean stem(FontResourceId id, int glyph, float size, PathSink sink) {
        sink.moveTo(0, -.25f);
        sink.lineTo(0, -8.25f);
        sink.lineTo(3, -8.25f);
        sink.lineTo(3, -.25f);
        sink.closePath();
        return true;
    }

    /// Positions a single white stem at a quarter-pixel phase.
    private static DisplayList tape() {
        var run = GlyphRun.of(new FontResourceId(1), 12, new int[]{1}, new float[]{0}, new float[]{0},
                new Rect(0, -12, 12, 12));
        return DisplayList.record(c -> c.drawGlyphRun(run, 4.25f, 12, Brush.solid(Color.WHITE)));
    }

    /// Renders the test stem on the requested backdrop.
    private static byte[] render(SubpixelLayout order, GlyphHintingMode hint, float scale, Color clear) {
        return render(order, hint, scale, clear, tape());
    }

    /// Returns premultiplied linear RGBA bytes with the selected text settings.
    private static byte[] render(SubpixelLayout order, GlyphHintingMode hint, float scale, Color clear, DisplayList tape) {
        var renderer = new CpuRenderer();
        renderer.configureText(order, hint);
        byte[] bytes = new byte[32*32*4];
        var target = CpuRenderTarget.of(MemorySegment.ofArray(bytes), 32, 32, 128,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.LINEAR_SRGB);
        renderer.renderDisplayList(tape, clear, scale, target, new SceneRenderResources(id -> null, DualSourceLcdRenderTest::stem));
        return bytes;
    }

    /// Subpixel filtering reaches the tile on either side of an added or removed glyph.
    @Test void partialDamageAcrossTiles() {
        var renderer = new CpuRenderer();
        var resources = new SceneRenderResources(id -> null, RenderFixtures::glyph);
        var run = GlyphRun.of(RenderFixtures.FONT, 12, new int[]{1}, new float[]{0}, new float[]{0},
                new Rect(0, 0, 3, 7));
        var size = new Size(64, 32);
        var empty = Scene.of(0, size, 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, DisplayList.EMPTY));
        var actual = RenderFixtures.target(MemorySegment.ofArray(new byte[64 * 32 * 4]), 64, 32);
        var expected = RenderFixtures.target(MemorySegment.ofArray(new byte[64 * 32 * 4]), 64, 32);
        for (var layout : java.util.List.of(SubpixelLayout.RGB_HORIZONTAL, SubpixelLayout.BGR_HORIZONTAL)) {
            renderer.configureText(layout, GlyphHintingMode.NONE);
            for (int x : new int[]{29, 32}) {
                var list = DisplayList.record(c -> c.drawGlyphRun(run, x, 4, RenderFixtures.WHITE));
                var text = Scene.of(1, size, 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, list));
                renderer.render(empty, actual, resources);
                renderer.render(text, actual, resources, SceneDamage.computeDamage(empty, text));
                renderer.render(text, expected, resources);
                assertEquals(-1L, expected.segment().mismatch(actual.segment()));
                renderer.render(empty, actual, resources, SceneDamage.computeDamage(text, empty));
                renderer.render(empty, expected, resources);
                assertEquals(-1L, expected.segment().mismatch(actual.segment()));
            }
        }
    }

    /// Reversing the layout swaps red and blue only where LCD filtering is enabled.
    @Test void channelsAndFallback() {
        var rgb = render(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.NONE, 1, Color.BLACK);
        var bgr = render(SubpixelLayout.BGR_HORIZONTAL, GlyphHintingMode.NONE, 1, Color.BLACK);
        int edge = (8 * 32 + 4) * 4;
        assertNotEquals(rgb[edge], rgb[edge+2]);
        assertEquals(rgb[edge], bgr[edge+2]);
        assertEquals(rgb[edge+2], bgr[edge]);
        assertEquals(255, (rgb[edge] & 255) + (rgb[edge+12] & 255), 1);
        assertArrayEquals(render(SubpixelLayout.NONE, GlyphHintingMode.NONE, 1, Color.TRANSPARENT),
                render(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.NONE, 1, Color.TRANSPARENT));
    }

    /// Only opaque destination pixels can use independent channel coverage.
    @Test void clearedBackgroundUsesScalarCoverage() {
        var text = tape();
        var list = DisplayList.record(c -> {
            c.withLayer(LayerSpec.blend(BlendMode.CLEAR), v -> {});
            c.drawDisplayList(text);
        });
        var reference = render(SubpixelLayout.NONE, GlyphHintingMode.NONE, 1, Color.BLACK, list);
        int center = (8 * 32 + 5) * 4;
        assertEquals(255, reference[center + 3] & 255);
        for (var layout : java.util.List.of(SubpixelLayout.RGB_HORIZONTAL, SubpixelLayout.BGR_HORIZONTAL)) {
            var result = render(layout, GlyphHintingMode.NONE, 1, Color.BLACK, list);
            for (int i = 0; i < result.length; i++) assertEquals(reference[i] & 255, result[i] & 255, 1);
        }
    }

    /// Vertical fitting is limited to low display scales.
    @Test void verticalHinting() {
        int edge = (3 * 32 + 5) * 4;
        var raw = render(SubpixelLayout.NONE, GlyphHintingMode.NONE, 1, Color.BLACK);
        var hinted = render(SubpixelLayout.NONE, GlyphHintingMode.AUTO_VERTICAL, 1, Color.BLACK);
        assertNotEquals(0, raw[edge]);
        assertEquals(0, hinted[edge]);
        assertArrayEquals(render(SubpixelLayout.NONE, GlyphHintingMode.NONE, 2, Color.BLACK),
                render(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.AUTO_VERTICAL, 2, Color.BLACK));
    }

    /// Rotation, isolation and vertical layout require scalar coverage.
    @Test void opaqueAndIsolatedInk() {
        var run = GlyphRun.of(new FontResourceId(1), 12, new int[]{1}, new float[]{0}, new float[]{0},
                new Rect(0, -12, 12, 12));
        var dark = DisplayList.record(c -> c.drawGlyphRun(run, 4.25f, 12, Brush.solid(Color.BLACK)));
        var pixels = render(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.NONE, 1, Color.WHITE, dark);
        int edge = (8 * 32 + 4) * 4;
        assertNotEquals(pixels[edge], pixels[edge+2]);
        var layer = DisplayList.record(c -> c.withLayer(LayerSpec.opacity(.7f),
                d -> d.drawGlyphRun(run, 4.25f, 12, Brush.solid(Color.BLACK))));
        var rotated = DisplayList.record(c -> c.withTransform(Affine.rotate(.1f),
                d -> d.drawGlyphRun(run, 4.25f, 12, Brush.solid(Color.BLACK))));
        var upright = GlyphRun.of(run.fontId(), 12, run.orientation(), new int[]{1}, new float[]{0}, new float[]{0},
                run.bounds(), run.variations(), false, 0, true);
        var column = DisplayList.record(c -> c.drawGlyphRun(upright, 4.25f, 12, Brush.solid(Color.BLACK)));
        for (var tape : java.util.List.of(layer, rotated, column)) {
            assertArrayEquals(render(SubpixelLayout.NONE, GlyphHintingMode.NONE, 1, Color.WHITE, tape),
                    render(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.NONE, 1, Color.WHITE, tape));
        }
    }
}
