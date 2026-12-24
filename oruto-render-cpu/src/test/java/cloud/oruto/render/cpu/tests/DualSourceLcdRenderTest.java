package cloud.oruto.render.cpu.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.base.color.*;
import cloud.oruto.base.geometry.*;
import cloud.oruto.base.resource.*;
import cloud.oruto.render.cpu.*;
import cloud.oruto.scene.*;
import java.lang.foreign.MemorySegment;

@NotNullByDefault
final class DualSourceLcdRenderTest {
    private static boolean stem(FontResourceId id, int glyph, float size, PathSink sink) {
        sink.moveTo(0, -.25f);
        sink.lineTo(0, -8.25f);
        sink.lineTo(3, -8.25f);
        sink.lineTo(3, -.25f);
        sink.closePath();
        return true;
    }

    private static DisplayList tape() {
        var run = GlyphRun.of(new FontResourceId(1), 12, new int[]{1}, new float[]{0}, new float[]{0},
                new Rect(0, -12, 12, 12));
        return DisplayList.record(c -> c.drawGlyphRun(run, 4.25f, 12, Brush.solid(Color.WHITE)));
    }

    private static byte[] render(SubpixelLayout order, GlyphHintingMode hint, float scale, Color clear) {
        return render(order, hint, scale, clear, tape());
    }

    private static byte[] render(SubpixelLayout order, GlyphHintingMode hint, float scale, Color clear, DisplayList tape) {
        var renderer = new CpuRenderer();
        renderer.configureText(order, hint);
        byte[] bytes = new byte[32*32*4];
        var target = CpuRenderTarget.of(MemorySegment.ofArray(bytes), 32, 32, 128,
                CpuPixelFormat.RGBA8_UNORM, CpuAlphaMode.PREMULTIPLIED, ColorSpace.LINEAR_SRGB);
        renderer.renderDisplayList(tape, clear, scale, target, new RenderResources(id -> null, DualSourceLcdRenderTest::stem));
        return bytes;
    }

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

    @Test void verticalHinting() {
        int edge = (3 * 32 + 5) * 4;
        var raw = render(SubpixelLayout.NONE, GlyphHintingMode.NONE, 1, Color.BLACK);
        var hinted = render(SubpixelLayout.NONE, GlyphHintingMode.AUTO_VERTICAL, 1, Color.BLACK);
        assertNotEquals(0, raw[edge]);
        assertEquals(0, hinted[edge]);
        assertArrayEquals(render(SubpixelLayout.NONE, GlyphHintingMode.NONE, 2, Color.BLACK),
                render(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.AUTO_VERTICAL, 2, Color.BLACK));
    }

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
