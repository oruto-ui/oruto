package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.lang.foreign.MemorySegment;
import java.io.IOException;
import java.util.*;
import org.glavo.oruto.font.*;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.OutlineHinting.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;

/// Observable results of small TrueType programs, including component-local execution.
@NotNullByDefault
final class TrueTypeHintingVmTest {
    /// Tracks extrema and the first emitted point.
    @NotNullByDefault
    static final class Probe implements GlyphOutlineSink {
        /// First point and greatest coordinates.
        float x, y, right = -Float.MAX_VALUE, top = -Float.MAX_VALUE;
        /// Whether the fitted path requested overlap handling.
        boolean overlap;

        /// Overlap metadata must precede all coordinates.
        @Override public void overlappingContours() {
            assertEquals(0, count);
            overlap = true;
        }

        /// Number of received contours.
        int count;

        /// Records a contour origin.
        @Override public void moveTo(float a, float b) {
            if (count++ == 0) {
                x = a;
                y = b;
            }
            lineTo(a, b);
        }

        /// Checks bounded device coordinates.
        @Override public void lineTo(float a, float b) {
            assertTrue(Math.abs(a) < 1_000_000 && Math.abs(b) < 1_000_000);
            right = Math.max(right, a);
            top = Math.max(top, b);
        }

        /// Includes the control point.
        @Override public void quadTo(float a, float b, float c, float d) {
            lineTo(a, b);
            lineTo(c, d);
        }

        /// Only quadratic outlines are expected.
        @Override public void cubicTo(float a, float b, float c, float d, float e, float f) { fail(); }

        /// No extra point for closure.
        @Override public void closePath() {}
    }

    /// Embeds instructions before the rectangle's compressed flags.
    static TestFontBuilder font(byte[] code) {
        return build(new TestFontBuilder(), code);
    }

    /// Includes an attached component and a rounded offset with a parent program.
    private static TestFontBuilder build(TestFontBuilder builder, byte[] code) {
        byte[] glyph = cat(words(1, 0, 0, 200, 400, 3, code.length), code,
                Arrays.copyOfRange(rectangle(), 14, rectangle().length));
        return builder.glyphs(false, glyph, composite(0x307, 0, 0, 120, 5, 0x00b1, 0, 0x4800),
                        composite(0x223, 0, 0, 0, 1, 0, 2, 0))
                .put(MAXP, cat(ints(65536), words(3, 4, 1, 8, 2, 2, 8, 16, 16, 8, 256, 256, 2, 2)));
    }

    /// Emits one glyph with an explicit grid fitting policy.
    static Probe probe(FontFace face, int glyph, float size, OutlineHinting mode) {
        var p = new Probe();
        assertTrue(face.emitOutline(glyph, size, false, mode, p, new GlyphOutlineScratch()));
        return p;
    }

    /// Two half-unit contributions round independently in a hinted component.
    @Test void componentMatrix() {
        var face = FontFace.parse(font(bytes(0x00)).glyphs(false, rectangle(),
                composite(0x83, 0, 0, 0, 64, 0, 32, 16384)).put(PREP, bytes(0x00)).build());
        var hinted = probe(face, 1, 10, SMOOTH);
        var plain = probe(face, 1, 10, NONE);
        assertEquals(2f / 64, hinted.right - hinted.x);
        assertEquals(1f / 64, plain.right - plain.x);
    }

    /// Raster-only scaling bypasses instructions and preserves subsequent design and fitted walks.
    @Test void unhintedRaster() {
        var face = FontFace.parse(font(bytes(0, 0xb1, 0, 64, 0x48)).build());
        var scratch = new GlyphOutlineScratch();
        for (int i = 0; i < 2; i++) {
            var mask = new Probe();
            assertTrue(face.emitRasterOutline(0, 12, OutlineHinting.NONE, mask, scratch));
            assertEquals(0, mask.y, 0);
            assertEquals(154, (mask.right - mask.x) * 64);
            var design = new Probe();
            assertTrue(face.emitOutline(0, 12, false, NONE, design, scratch));
            assertEquals(2.4f, design.right - design.x, 1e-6f);
            var fitted = new Probe();
            assertTrue(face.emitOutline(0, 12, false, SMOOTH, fitted, scratch));
            assertEquals(1, fitted.y);
        }
    }

    /// A bearing distinct from xMin must not shift the mask away from the layout ink.
    @Test void unhintedRasterRetainsDesignPen() {
        var face = FontFace.parse(font(bytes(0)).put(HMTX, words(500, 100, 600, 12, -7)).build());
        var mask = new Probe();
        assertTrue(face.emitRasterOutline(0, 20, NONE, mask, new GlyphOutlineScratch()));
        assertEquals(0, mask.x);
        assertEquals(4, mask.right);
    }

    /// Overlap flags and duplicate components apply to just one glyph in a shared workspace.
    @Test void overlapMetadata() {
        byte[] marked = rectangle();
        marked[14] |= 0x40;
        var face = FontFace.parse(font(bytes(0x00)).glyphs(false, marked, rectangle(),
                composite(35, 1, 0, 0, 3, 1, 0, 0), composite(0x403, 1, 0, 0))
                .put(PREP, bytes(0x00)).build());
        var scratch = new GlyphOutlineScratch();
        for (int glyph : new int[]{0, 1, 2, 3, 1}) {
            var sink = new Probe();
            assertTrue(face.emitOutline(glyph, 12, false, SMOOTH, sink, scratch));
            assertEquals(glyph != 1, sink.overlap);
        }
    }

    /// Executes a vertical stack expression as the first point's coordinate.
    private static float expression(int... program) {
        var face = FontFace.parse(font(cat(bytes(0, 0xb0, 0), bytes(program), bytes(0x48))).build());
        return probe(face, 0, 13, STRONG).y * 64;
    }

    /// Tests push widths, stack ordering, arithmetic and control transfers.
    @Test void stackAndFlow() {
        assertEquals(80, expression(0xb0, 40, 0x20, 0x60));
        assertEquals(7, expression(0xb1, 7, 11, 0x23, 0x61, 0x64, 0xb0, 3, 0x60));
        assertEquals(14, expression(0xb2, 7, 4, 2, 0x25, 0x23, 0x21, 0x60));
        assertEquals(9, expression(0xb2, 9, 4, 2, 0x26, 0x23, 0x21));
        assertEquals(5, expression(0x40, 3, 5, 4, 3, 0x8a, 0x23, 0x21, 0x23, 0x21));
        assertEquals(-64, expression(0x41, 1, 255, 192));
        assertEquals(16, expression(0xb1, 32, 32, 0x63));
        assertEquals(32, expression(0xb1, 16, 32, 0x62));
        assertEquals(13, expression(0x4b));
        assertEquals(8, expression(0xb0, 0, 0x58, 0xb0, 0x59, 0x1b, 0xb0, 8, 0x59));
        assertEquals(10, expression(0xb0, 2, 0x1c, 0x21, 0xb0, 10));
        assertEquals(10, expression(0xb1, 2, 1, 0x78, 0x21, 0xb0, 10));
        assertEquals(10, expression(0xb1, 2, 0, 0x79, 0x21, 0xb0, 10));
    }

    /// Post-prep CVT and storage changes made by a glyph never leak into subsequent calls.
    @Test void definitions() {
        var builder = font(bytes(0, 0xb1, 0, 0, 0x43, 0xb0, 0, 0x45, 0x60, 0xb1, 2, 1, 0x2a,
                0x90, 0x48, 0xb1, 0, 12, 0x42, 0xb1, 0, 15, 0x44));
        builder.put(FPGM, bytes(0xb0, 1, 0x2c, 0xb0, 4, 0x60, 0x2d, 0xb0, 0x90, 0x89, 0xb0, 5, 0x60, 0x2d));
        builder.put(PREP, bytes(0xb1, 0, 9, 0x42, 0xb1, 0, 42, 0x44)).put(CVT, words(100));
        var face = FontFace.parse(builder.build());
        for (int i = 0; i < 40; i++) assertEquals(1, probe(face, 0, 10 + i % 19, SMOOTH).y);
    }

    /// Version 0 uses legacy grid fitting. Version 1 has an independent symmetric grid-fit flag.
    @Test void gaspGridFitFlags() {
        for (int flags = 0; flags < 16; flags++) {
            var face = FontFace.parse(new TestFontBuilder().put(GASP, words(1, 1, 65535, flags)).build());
            assertEquals((flags & 0x04) != 0, face.shouldGridFit(21), "version 1 flags " + flags);
        }
        var legacy = FontFace.parse(new TestFontBuilder().put(GASP, words(0, 3, 8, 2, 16, 1, 65535, 3)).build());
        assertFalse(legacy.shouldGridFit(8));
        assertTrue(legacy.shouldGridFit(9));
        assertTrue(legacy.shouldGridFit(21));
    }

    /// The last Microsoft YaHei Bold range requests symmetric smoothing without grid fitting.
    @Test void gaspSizeBoundaries() {
        var ranges = words(1, 3, 8, 0x0e, 16, 0x07, 65535, 0x0b);
        var face = FontFace.parse(new TestFontBuilder().put(GASP, ranges).build());
        assertTrue(face.shouldGridFit(8));
        assertTrue(face.shouldGridFit(16.49f));
        assertFalse(face.shouldGridFit(16.5f));
        assertFalse(face.shouldGridFit(21));
    }

    /// Missing, unsupported and truncated tables leave grid fitting available.
    @Test void unusableGasp() {
        assertTrue(FontFace.parse(new TestFontBuilder().build()).shouldGridFit(21));
        var builder = new TestFontBuilder();
        assertTrue(FontFace.parse(builder.put(GASP, words(2, 1, 65535, 0)).build()).shouldGridFit(21));
        assertTrue(FontFace.parse(builder.put(GASP, words(1, 2, 65535, 0)).build()).shouldGridFit(21));
    }

    /// Verifies compatibility mode and the three instruction controls.
    @Test void controls() {
        var b = font(bytes(0xb1, 0, 64, 0x48, 0, 0xb0, 2, 0x2f, 0x30));
        var face = FontFace.parse(b.build());
        assertTrue(face.hasTrueTypeInstructions());
        assertEquals(0, probe(face, 0, 13, SMOOTH).x);
        assertEquals(5, probe(face, 0, 13, SMOOTH).top);
        assertEquals(1, probe(face, 0, 13, STRONG).x);
        assertEquals(5.2f, probe(face, 0, 13, NONE).top, 1e-5);
        b.put(PREP, bytes(0xb1, 4, 3, 0x8e));
        assertEquals(1, probe(FontFace.parse(b.build()), 0, 13, SMOOTH).x);
        b.put(PREP, bytes(0xb1, 1, 1, 0x8e));
        assertEquals(5.2f, probe(FontFace.parse(b.build()), 0, 13, SMOOTH).top, 1e-5);
        b.put(PREP, bytes(0x7a, 0xb1, 2, 2, 0x8e));
        assertEquals(5, probe(FontFace.parse(b.build()), 0, 13, SMOOTH).top);
    }

    /// Exercises line vectors and move instructions on a rectangle with known point order.
    @Test void pointOperations() {
        assertEquals(16384, expression(0xb1, 2, 1, 0x06, 0x0c, 0x23, 0x21, 0x00));
        assertEquals(16384, expression(0xb1, 1, 0, 0x08, 0x0d, 0x21, 0x00));
        assertEquals(16384, expression(0xb1, 1, 0, 0x86, 0x0c, 0x21, 0x00));
        assertEquals(64, expression(0xb1, 1, 64, 0x38, 0xb0, 1, 0x46));
        assertEquals(64, expression(0xb1, 1, 64, 0x3a, 0xb0, 1, 0x46));
        assertEquals(320, expression(0xb0, 2, 0xc4, 0xb0, 2, 0x46));
        assertEquals(0, expression(0xb0, 2, 0x3c, 0xb0, 2, 0x46));
        assertEquals(167, expression(0xb1, 1, 2, 0x27, 0xb0, 2, 0x46));
        assertEquals(167, expression(0xb4, 0, 0, 2, 1, 3, 0x0f, 0xb0, 0, 0x46));
        assertEquals(320, expression(0xb0, 2, 0x2f, 0xb0, 3, 0x33, 0xb0, 3, 0x46));
        assertEquals(320, expression(0xb0, 2, 0x2f, 0xb0, 0, 0x35, 0xb0, 3, 0x46));
        var face = FontFace.parse(font(bytes(0, 0xb1, 2, 0, 0xe0)).put(CVT, words(500)).build());
        assertEquals(6.5f, probe(face, 0, 13, STRONG).top);
        var horizontal = FontFace.parse(font(bytes(1, 0xb0, 1, 0x2f, 0x31)).build());
        assertEquals(3, probe(horizontal, 0, 13, STRONG).right);
    }

    /// Replays deterministic valid expressions over both modes and a range of sizes.
    @Test void arithmeticSamples() {
        var random = new SplittableRandom(820025);
        for (int i = 0; i < 500; i++) {
            int a = random.nextInt(128), b = random.nextInt(128);
            int op = random.nextBoolean() ? 0x60 : 0x61;
            var face = FontFace.parse(font(bytes(0, 0xb2, 0, a, b, op, 0x48)).build());
            var mode = random.nextBoolean() ? STRONG : SMOOTH;
            assertEquals(op == 0x60 ? a + b : a - b, probe(face, 0, random.nextInt(8, 45), mode).y * 64);
        }
    }

    /// Covers all three ppem bands for point and CVT exceptions.
    @Test void deltas() {
        for (int band = 0; band < 3; band++) {
            int size = 9 + 16 * band;
            var point = FontFace.parse(font(bytes(0, 0xb0, 0, 0x2e, 0xb2, 8, 0, 1,
                    band == 0 ? 0x5d : 0x70 + band)).build());
            assertEquals(0.125f, probe(point, 0, size, SMOOTH).y);
            assertEquals(0, probe(point, 0, size + 1, SMOOTH).y);
            var cvt = FontFace.parse(font(bytes(0, 0xb2, 8, 0, 1, 0x73 + band, 0xb1, 0, 0, 0x3e))
                    .put(CVT, words(0)).build());
            assertEquals(0.125f, probe(cvt, 0, size, STRONG).y);
        }
    }

    /// Device features and variation values are available to glyph programs.
    @Test void variation() {
        var info = FontFace.parse(font(bytes(0, 0xb1, 0, 1, 0x88, 0x48)).build());
        assertEquals(40, probe(info, 0, 12, SMOOTH).y * 64);
        assertEquals(35, probe(info, 0, 12, STRONG).y * 64);
        var b = build(VariableFontAxisAndMetricsTest.variable(), bytes(0, 0xb1, 0, 0, 0x45, 0x91,
                0xb8, 0x40, 0, 0x54, 0x60, 0x92, 0x60, 0x48));
        b.put(CVT, words(100)).put(CVAR, cat(words(1, 0, 1, 14, 2, 0x8000, 16384), bytes(0, 100)));
        var base = FontFace.parse(b.build());
        var varied = base.withVariations(VariationSetting.weight(800));
        assertEquals(81, probe(base, 0, 10, SMOOTH).y * 64);
        assertEquals(146, probe(varied, 0, 10, SMOOTH).y * 64);
    }

    /// Local child fitting precedes attachment, offset rounding and the parent program.
    @Test void components() {
        var face = FontFace.parse(font(bytes(0, 0xb0, 0, 0x2e, 0xb0, 2, 0x2f, 0x30)).build());
        var first = probe(face, 1, 13, SMOOTH);
        assertEquals(0, first.y);
        assertEquals(7, first.top);
        var pair = probe(face, 2, 13, SMOOTH);
        assertEquals(2, pair.count);
        assertEquals(10, pair.top);
    }

    /// A missing CALL operand discards the simple child's edits but keeps the parent's placement.
    @Test void missingComponentCall() {
        var face = FontFace.parse(font(bytes(0, 0xb9, 0, 2, 2, 0, 0x48, 0x2b)).build());
        var scratch = new GlyphOutlineScratch();
        for (int i = 0; i < 2; i++) {
            var child = new Probe();
            assertTrue(face.emitOutline(0, 13, false, SMOOTH, child, scratch));
            assertEquals(5.2f, child.top, 1e-5f);
            var parent = new Probe();
            assertTrue(face.emitOutline(1, 13, false, SMOOTH, parent, scratch));
            assertEquals(0, parent.y);
            assertEquals(2 + 333f / 64, parent.top);
        }
    }

    /// A rejected standalone program yields the same mask as NONE without changing design geometry.
    @Test void rejectedRasterProgram() {
        var face = FontFace.parse(font(bytes(0, 0xb1, 0, 64, 0x48, 0x2b)).build());
        var scratch = new GlyphOutlineScratch();
        var plain = new Probe();
        var rejected = new Probe();
        assertTrue(face.emitRasterOutline(0, 12, NONE, plain, scratch));
        assertTrue(face.emitRasterOutline(0, 12, SMOOTH, rejected, scratch));
        assertEquals(plain.y, rejected.y);
        assertEquals(plain.right, rejected.right);
        assertEquals(154, (rejected.right - rejected.x) * 64);
        assertEquals(2.4f, probe(face, 0, 12, SMOOTH).right, 1e-6f);
    }

    /// Other operand errors still discard the entire composite.
    @Test void componentPopUnderflow() {
        var face = FontFace.parse(font(bytes(0x21)).build());
        var plain = probe(face, 1, 13, NONE);
        var result = probe(face, 1, 13, SMOOTH);
        assertEquals(plain.y, result.y);
        assertEquals(plain.top, result.top);
    }

    /// Reuses one workspace across formats, faces, policies and sizes.
    @Test void bundled() throws IOException {
        var scratch = new GlyphOutlineScratch();
        var p = new Probe();
        for (var name : List.of("slice.ttf", "triplets.ttf", "slice.woff2")) {
            var face = FontFace.parse(MemorySegment.ofArray(WebFontDecoderTest.fixture(name)));
            for (var mode : List.of(SMOOTH, STRONG)) {
                for (int id = 0; id < face.glyphCount(); id++) face.emitOutline(id, 14.5f, true, mode, p, scratch);
            }
        }
        assertTrue(p.count > 0);
    }
}
