package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.image.*;
import org.glavo.oruto.scene.strips.*;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.geometry.StrokeExpander;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;

/// Numerical checks of signed coverage, winding and clip backdrops.
@NotNullByDefault
class SparseStripsTest {
    /// Straight edges crossing several columns agree with the exact integral of a clamped ramp.
    @Test
    void crossingColumns() {
        for (float start : new float[]{0, 0.125f, 1.75f, 3, 3.99f, 4, 4.75f}) {
            for (float end : new float[]{4, 4.001f, 5.5f, 7.5f, 8, 11.75f}) {
                if (start >= end) continue;
                for (boolean reversed : new boolean[]{false, true}) {
                    var path = Path.builder();
                    path.moveTo(start, 0);
                    if (reversed) {
                        path.lineTo(12, 0);
                        path.lineTo(12, 1);
                        path.lineTo(end, 1);
                    } else {
                        path.lineTo(end, 1);
                        path.lineTo(12, 1);
                        path.lineTo(12, 0);
                    }
                    path.closePath();
                    float[] values = draw(path.build(), Affine.IDENTITY, FillRule.NON_ZERO);
                    for (int x = 0; x < 12; x++) {
                        double fraction = primitive(x + 1, start, end) - primitive(x, start, end);
                        assertEquals(fraction * 255, Math.round(values[x] * 255), 0.50000001);
                    }
                }
            }
        }
    }

    /// Integral of the one-row coverage function from its left endpoint to x.
    private static double primitive(double x, double start, double end) {
        double d = Math.clamp(x - start, 0, end - start);
        return d * d / (2 * (end - start)) + Math.max(0, x - end);
    }

    /// In-place retention moves both full boundary blocks and repeated interior spans.
    @Test
    void retainCoverage() {
        var actual = new StripRasterizer();
        var expected = new StripRasterizer();
        var lines = new LineBuffer();
        boolean[] keep = {true, false, true, true, false, true};
        int[] offsets = new int[keep.length + 1];
        for (int i = 0; i < keep.length; i++) {
            var path = Path.builder().addCircle(40, 40, 3 + i * 6).build();
            lines.reset(0, 0, 96, 96);
            PathFlattener.flatten(path, Affine.IDENTITY, 0.003f, true, lines);
            actual.append(lines, FillRule.NON_ZERO);
            offsets[i + 1] = actual.size();
            if (keep[i]) expected.append(lines, FillRule.NON_ZERO);
        }
        assertThrows(IllegalArgumentException.class, () -> actual.retain(offsets, keep, keep.length - 1));
        actual.retain(offsets, keep, keep.length);
        assertEquals(expected.size(), actual.size());
        assertEquals(expected.alphaByteCount(), actual.alphaByteCount());
        for (int i = 0; i < actual.size(); i++) {
            assertEquals(expected.left(i), actual.left(i));
            assertEquals(expected.right(i), actual.right(i));
            assertEquals(expected.top(i), actual.top(i));
            assertEquals(expected.alphaPitch(i), actual.alphaPitch(i));
            assertEquals(expected.alphaOffset(i), actual.alphaOffset(i));
        }
        for (int i = 0; i < actual.alphaByteCount(); i++) assertEquals(expected.alphaByte(i), actual.alphaByte(i));
        actual.retain(new int[]{0, actual.size()}, new boolean[]{false}, 1);
        assertEquals(0, actual.size());
        assertEquals(0, actual.alphaByteCount());
    }

    /// Renders the path into a unit coverage grid.
    private static float[] draw(Path p, Affine matrix, FillRule rule) {
        var lines = new LineBuffer();
        lines.reset(0, 0, 100, 100);
        PathFlattener.flatten(p, matrix, 0.01f, true, lines);
        var strips = new StripRasterizer();
        strips.append(lines, rule);
        float[] mask = new float[10000];
        strips.copy(0, strips.size(), 0, 0, 100, 100, mask);
        return mask;
    }

    /// Fragment sorting is stable across band, byte and scratch-size boundaries.
    @Test
    void reorderedBands() {
        var lines = new LineBuffer();
        var strips = new StripRasterizer();
        for (int height : new int[]{5, 13, 21, 401, 64, 1}) {
            lines.reset(0, 0, 4096, height);
            lines.accept(4090.5f, height, 4090.5f, 0);
            lines.accept(14.25f, 0, 14.25f, height);
            lines.accept(280.5f, height, 280.5f, 0);
            lines.accept(280.75f, 0, 280.75f, height);
            strips.reset();
            strips.append(lines, FillRule.NON_ZERO);
            var row = new float[4096];
            for (int y = 0; y < height; y++) {
                strips.copy(0, strips.size(), 0, y, 4096, 1, row);
                assertEquals(0, row[13]);
                assertEquals(191 / 255f, row[14]);
                assertEquals(1, row[278]);
                assertEquals(191 / 255f, row[280]);
                assertEquals(128 / 255f, row[4090]);
                assertEquals(0, row[4091]);
            }
        }
    }

    /// Reads irregular tiles from sparse bands without losing strips at either edge.
    @Test
    void windowedReads() {
        var path = Path.builder();
        for (int y = 0; y < 70; y += 7) {
            for (int x = (y % 3) * 2; x < 157; x += 9)
                path.addRect(new Rect(x + 0.25f, y + 0.5f, 5.5f, 4.25f));
        }
        var lines = new LineBuffer();
        lines.reset(0, 0, 158, 70);
        PathFlattener.flatten(path.build(), Affine.IDENTITY, 0.01f, true, lines);
        var strips = new StripRasterizer();
        strips.append(lines, FillRule.NON_ZERO);
        var full = new float[158 * 70];
        strips.copy(0, strips.size(), 0, 0, 158, 70, full);
        var tile = new float[19 * 11];
        for (int y = -1; y < 70; y += 5) {
            for (int x = -2; x < 158; x += 13) {
                strips.copy(0, strips.size(), x, y, 19, 11, tile);
                for (int j = 0; j < tile.length; j++) {
                    int px = x + j % 19, py = y + j / 19;
                    assertEquals(px < 0 || py < 0 || px >= 158 || py >= 70 ? 0 : full[py * 158 + px], tile[j]);
                }
            }
        }
    }

    /// A transformed, clipped paint uses the same coverage as rendering through a path mask.
    @Test
    void directVectorPaint() {
        var p = Path.builder().addRect(new Rect(0.25f, 3.25f, 77, 63.5f)).build();
        var clip = RoundedRect.of(3, 5, 80, 74, 10);
        var matrix = Affine.skew(0.2f, 0.1f);
        var paint = Gradient.linearOklab(5, 7, 90, 42, Color.WHITE, Color.BLACK);
        var direct = DisplayList.record(c -> c.withClip(clip, v -> v.withTransform(matrix,
                s -> s.fillPath(p, FillRule.NON_ZERO, paint))));
        var masked = DisplayList.record(c -> c.withClip(clip, v -> v.withTransform(matrix,
                s -> s.withClip(p, FillRule.NON_ZERO, t -> t.fillRect(new Rect(-20, -20, 150, 150), paint)))));
        assertArrayEquals(RenderFixtures.render(masked), RenderFixtures.render(direct));
    }

    /// Apply the fill rule to each part of a pixel before averaging the filled area.
    @Test
    void fractionalWinding() {
        var rect = new Rect(0.5f, 0, 2, 2);
        var single = Path.builder().addRect(rect).build();
        var twice = Path.builder().addRect(rect).addRect(rect).build();
        assertArrayEquals(draw(single, Affine.IDENTITY, FillRule.NON_ZERO),
                draw(twice, Affine.IDENTITY, FillRule.NON_ZERO));
        assertEquals(0, area(draw(twice, Affine.IDENTITY, FillRule.EVEN_ODD)));
        var overlap = Path.builder().addRect(new Rect(0, 0, 0.75f, 1))
                .addRect(new Rect(0.25f, 0, 0.75f, 1)).build();
        assertEquals(1, draw(overlap, Affine.IDENTITY, FillRule.NON_ZERO)[0]);
        assertEquals(128 / 255f, draw(overlap, Affine.IDENTITY, FillRule.EVEN_ODD)[0]);
        var crossed = Path.builder();
        crossed.moveTo(0, 0);
        crossed.lineTo(1, 1);
        crossed.lineTo(0, 1);
        crossed.lineTo(1, 0);
        crossed.closePath();
        for (var rule : FillRule.values()) assertEquals(128 / 255f, draw(crossed.build(), Affine.IDENTITY, rule)[0]);
    }

    /// Overlapping segments of a dashed curve cover about 85% of each pixel when integrated by horizontal slices.
    @Test
    void dashedCurveOverlaps() {
        var path = Path.builder();
        path.moveTo(12, 88);
        for (int x = 12; x < 228; x += 36) {
            path.cubicTo(x + 30, 0, x - 6, 174, x + 36, 88);
        }
        path.cubicTo(228, 174, 12, 174, 12, 88);
        path.closePath();
        var style = Stroke.width(3).capRound().joinRound().dashed(8, 4);
        var list = DisplayList.record(c -> c.withTransform(Affine.translate(-136, -56),
                v -> v.strokePath(path.build(), style, RenderFixtures.WHITE)));
        var pixels = RenderFixtures.render(list);
        assertEquals(217, RenderFixtures.alpha(pixels, 90, 33), 1);
        assertEquals(217, RenderFixtures.alpha(pixels, 2, 55), 1);
    }

    /// At y = 16/7 the two diagonals exchange order inside pixel (1, 2).
    @Test
    void fractionalCrossing() {
        var crossed = Path.builder();
        crossed.moveTo(0, 0);
        crossed.lineTo(3, 4);
        crossed.lineTo(0, 4);
        crossed.lineTo(3, 1);
        crossed.closePath();
        for (var rule : FillRule.values()) {
            var mask = draw(crossed.build(), Affine.IDENTITY, rule);
            assertEquals(Math.round(255 * 10 / 21f) / 255f, mask[201]);
        }
    }

    /// Restricting scanlines and columns preserves the original edge equations and winding.
    @Test
    void clippedWorkWindow() {
        var path = Path.builder();
        path.moveTo(-180, -130);
        path.cubicTo(310.75f, 7.25f, -18.25f, 27.25f, -50, 205);
        path.lineTo(130, -97.125f);
        path.lineTo(74, 100);
        path.lineTo(-102, 87);
        path.closePath();
        var p = path.build();
        var lines = new LineBuffer();
        var strips = new StripRasterizer();
        for (var rule : FillRule.values()) {
            var full = draw(p, Affine.IDENTITY, rule);
            for (int top = 1; top < 80; top += 3) {
                lines.reset(17, top, 76, top + 17);
                PathFlattener.flatten(p, Affine.IDENTITY, 0.01f, true, lines);
                strips.reset();
                strips.append(lines, rule);
                var mask = new float[59 * 17];
                strips.copy(0, strips.size(), 17, top, 59, 17, mask);
                for (int i = 0; i < mask.length; i++)
                    assertEquals(full[(top + i / 59) * 100 + 17 + i % 59], mask[i]);
            }
        }
    }

    /// Integrates raster coverage.
    private static double area(float[] mask) {
        double sum = 0;
        for (float value : mask) sum += value;
        return sum;
    }

    /// Compares axis-aligned and rotated areas with analytic geometry.
    @Test
    void areas() {
        var rect = Path.builder().addRect(new Rect(10.25f, 10.5f, 20.5f, 15.25f)).build();
        assertEquals(20.5*15.25, area(draw(rect, Affine.IDENTITY, FillRule.NON_ZERO)), 0.05);
        var rot = Affine.translate(40, 5).multiply(Affine.rotate((float) Math.toRadians(37)));
        assertEquals(20.5*15.25, area(draw(rect, rot, FillRule.NON_ZERO)), 1.5);
        var left = Path.builder().addRect(new Rect(-20, 0, 40, 60)).build();
        var mask = draw(left, Affine.IDENTITY, FillRule.NON_ZERO);
        assertEquals(1200, area(mask));
        assertEquals(1, mask[0]);
        var circle = Path.builder().addCircle(50, 50, 40).build();
        assertEquals(Math.PI * 1600, area(draw(circle, Affine.IDENTITY, FillRule.NON_ZERO)), 25);
    }

    /// Both winding rules distinguish holes and opposite contours.
    @Test
    void rings() {
        var b = Path.builder().addCircle(50, 50, 40);
        var inner = Path.builder().addCircle(50, 50, 20).build();
        inner.forEach(b);
        assertEquals(0, draw(b.build(), Affine.IDENTITY, FillRule.EVEN_ODD)[5050]);
        assertEquals(1, draw(b.build(), Affine.IDENTITY, FillRule.NON_ZERO)[5050]);
        b = Path.builder().addCircle(50, 50, 40);
        inner.transformed(new Affine(-1, 0, 100, 0, 1, 0)).forEach(b);
        assertEquals(0, draw(b.build(), Affine.IDENTITY, FillRule.NON_ZERO)[5050]);
    }

    /// Rasterizes a stroke outline.
    private static float[] stroke(Path p, Stroke style) {
        var out = Path.builder();
        StrokeExpander.expand(p, style, 0.01f, out);
        return draw(out.build(), Affine.IDENTITY, FillRule.NON_ZERO);
    }

    /// Checks stroke areas and round-trips the ring through the PNG codec.
    @Test
    void strokes() {
        var b = Path.builder();
        b.moveTo(10, 20);
        b.lineTo(90, 20);
        assertEquals(320, area(stroke(b.build(), Stroke.width(4))), 0.1);
        assertEquals(160, area(stroke(b.build(), Stroke.width(4).dashed(5, 5))), 0.1);
        b.lineTo(90, 70);
        assertEquals(520, area(stroke(b.build(), Stroke.width(4))), 0.1);
        var mask = stroke(Path.builder().addCircle(50, 50, 30).build(), Stroke.width(4));
        assertEquals(240 * Math.PI, area(mask), 3);
        for (int i = 0; i < 10000; i++) assertEquals(mask[i], mask[9999-i], 0.01);
        try (var image = PixelBuffer.allocateHeap(100, 100, PixelFormat.R8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            for (int i = 0; i < mask.length; i++) image.segment().set(JAVA_BYTE, i, (byte) Math.round(mask[i]*255));
            var codecs = ImageCodecRegistry.createDefault();
            var bytes = codecs.encodeToBytes(ImageFormat.PNG, image, EncodeOptions.defaults());
            try (var decoded = codecs.decode(MemorySegment.ofArray(bytes))) {
                assertEquals(-1, image.segment().mismatch(decoded.segment()));
                assertNotEquals(0, decoded.segment().get(JAVA_BYTE, 5080));
            }
        }
    }
}
