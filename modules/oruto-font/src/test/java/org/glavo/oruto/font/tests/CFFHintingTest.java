package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.font.*;
import org.glavo.oruto.font.internal.hint.CFFHintMap;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import static org.glavo.oruto.font.tests.VariableFontAxisAndMetricsTest.*;

/// Private alignment zones, stem masks and CFF2 variation blending.
@NotNullByDefault
final class CFFHintingTest {
    /// Rounded vertical scale for a ten-pixel em with 1000 design units.
    private static final double SCALE_10 = 655.0 / 65536;

    /// Distinct line endpoints can share a grid point. Cubic controls floor before Y inversion.
    @Test void smoothDeviceGrid() {
        byte[] code = bytes(139, 189, 1, 136, 136, 21, 140, 140, 5, 140, 140, 141, 141, 140, 140, 8);
        var face = CFFOutlineTest.face(true, cat(bytes(2, 0, 5, 0, 2, 150, 17), ints(0),
                CFFOutlineTest.index(true, code)));
        var scratch = new GlyphOutlineScratch();
        var out = new OutlineProbe();
        for (boolean flip : new boolean[]{true, false}) {
            out.reset();
            assertTrue(face.emitOutline(0, 10, flip, OutlineHinting.SMOOTH, out, scratch));
            assertEquals(10, out.used);
            int i = 0;
            for (int unit : new int[]{-2, -2, -1, 0, 1}) {
                assertEquals(unit, out.coords[i++] * 64);
                assertEquals(flip ? -(float) unit : unit, out.coords[i++] * 64);
            }
        }
    }

    /// Wide outlines expose scale quantization without changing the layout advance.
    @Test void wideGlyphScale() {
        byte[] path = bytes(139, 139, 21, 28, 11, 110, 6);
        var scratch = new GlyphOutlineScratch();
        var out = new OutlineProbe();
        for (boolean hinted : new boolean[]{true, false}) {
            byte[] code = hinted ? cat(bytes(139, 189, 1), path) : path;
            var face = CFFOutlineTest.face(true, cat(bytes(2, 0, 5, 0, 2, 150, 17), ints(0),
                    CFFOutlineTest.index(true, code)));
            float advance = face.scaledHorizontalAdvance(0, 12);
            for (var mode : OutlineHinting.values()) {
                out.reset();
                face.emitOutline(0, 12, false, mode, out, scratch);
                boolean fixed = mode == OutlineHinting.AUTO_LIGHT || hinted && mode == OutlineHinting.SMOOTH;
                assertEquals(fixed ? 2245.0 / 64 : 35.112, out.coords[2], 1e-5, mode::name);
                assertEquals(advance, face.scaledHorizontalAdvance(0, 12));
            }
        }
    }

    /// A stemless CFF2 glyph still uses light device coordinates on both axes.
    @Test void lightWithoutStems() {
        byte[] path = bytes(28, 11, 110, 28, 11, 110, 21, 149, 6);
        var face = CFFOutlineTest.face(true, cat(bytes(2, 0, 5, 0, 2, 150, 17), ints(0),
                CFFOutlineTest.index(true, path)));
        var scratch = new GlyphOutlineScratch();
        var out = new OutlineProbe();
        assertTrue(face.emitOutline(0, 12, false, OutlineHinting.AUTO_LIGHT, out, scratch));
        assertEquals(2245, out.coords[0] * 64);
        assertEquals(2245, out.coords[1] * 64);
        for (var mode : new OutlineHinting[]{OutlineHinting.SMOOTH, OutlineHinting.AUTO_LIGHT}) {
            out.reset();
            assertTrue(face.emitRasterOutline(0, 12, mode, out, scratch));
            assertEquals(2245, out.coords[0] * 64);
            assertEquals(-2245, out.coords[1] * 64);
        }
    }

    /// At a near tie the fixed scale makes the upper edge closer to a pixel boundary.
    @Test void fractionalEdgeChoice() {
        var map = new CFFHintMap();
        map.reset(.01, 0, true);
        map.declare(0, new double[]{50, 100}, 2, true);
        assertEquals(1 - 100 * SCALE_10, map.mapY(50));
        assertEquals(1, map.mapY(150));
    }

    /// Small sizes boost the flat edge while suppressing the overshoot itself.
    @Test void smallBlueZones() {
        var map = new CFFHintMap();
        map.reset(.01, 0, true);
        map.parameter(6, new double[]{-13, 13, 540, 14, 178, 13}, 6);
        map.declare(0, new double[]{-13, 66, 627, 65}, 4, true);
        assertEquals(0, map.mapY(-13));
        assertEquals(8, map.mapY(745));
        assertEquals(8 - 65 * SCALE_10, map.mapY(680));
    }

    /// A half-unit edge must round before the adjacent interval's slope is computed.
    @Test void fractionalBlueStem() {
        var map = new CFFHintMap();
        map.reset(.016, 0, true);
        map.parameter(6, new double[]{-10, 10, 716, 15}, 4);
        map.declare(0, new double[]{0, 35.5, 680.5, -20}, 4, true);
        assertEquals(37240.0 / 65536, map.mapY(35.5));
        assertEquals(696.0 / 64, map.mapY(649));
        assertEquals(12, map.mapY(716));
    }

    /// A negative half step below a top stem rounds downward even with a positive anchor.
    @Test void belowFractionalStem() {
        var map = new CFFHintMap();
        map.reset(.016, 0, true);
        map.parameter(6, new double[]{-10, 10, 748, 15}, 4);
        map.declare(0, new double[]{711.5, 36.5}, 2, true);
        assertEquals(748144.0 / 65536, map.mapY(711.5));
        assertEquals(743423.0 / 65536, map.mapY(707));
        assertEquals(752865.0 / 65536, map.mapY(716));
    }

    /// The initial map includes an inactive top ghost and preserves the baseline.
    @Test void maskedBlueAnchor() {
        var map = new CFFHintMap();
        map.reset(.01, 0, true);
        map.parameter(6, new double[]{-10, 10, 730, 15}, 4);
        map.declare(0, new double[]{350, 60, 320, -20}, 4, true);
        map.mask(java.lang.foreign.MemorySegment.ofArray(bytes(128)), 0);
        assertEquals(4, map.mapY(350));
        assertEquals(4 + 60 * SCALE_10, map.mapY(410));
    }

    /// A raised stem keeps its first-pass slopes on both sides while the anchors stay ordered.
    @Test void counterAdjustmentSlope() {
        var map = new CFFHintMap();
        map.reset(.01, 0, true);
        map.parameter(1217, new double[]{1}, 1);
        map.declare(0, new double[]{409, 47, 132, 52, 50, 47}, 6, true);
        assertEquals(5, map.mapY(456));
        assertEquals(7, map.mapY(640));
        assertEquals(5 + 84 * (496.0 / 65536), map.mapY(540));
        assertEquals(7 + 48 * (1325.0 / 65536), map.mapY(688));
        assertTrue(map.mapY(688) > map.mapY(690));
        int[] edges = {409, 456, 588, 640, 690, 737};
        for (int i = 1; i < edges.length; i++) assertTrue(map.mapY(edges[i - 1]) < map.mapY(edges[i]));
    }

    /// Smooth fitting aligns the nearest edge without thickening a fractional stem.
    @Test void fractionalStem() {
        byte[] code = bytes(169, 199, 1, 149, 169, 21, 139, 199, 5);
        var face = CFFOutlineTest.face(true, cat(bytes(2, 0, 5, 0, 2, 150, 17), ints(0),
                CFFOutlineTest.index(true, code)));
        var scratch = new GlyphOutlineScratch();
        var out = new OutlineProbe();
        for (var mode : new OutlineHinting[]{OutlineHinting.SMOOTH, OutlineHinting.STRONG, OutlineHinting.SMOOTH}) {
            out.reset();
            face.emitOutline(0, 10, false, mode, out, scratch);
            assertEquals(1, out.coords[3], 1e-5);
            assertEquals(mode == OutlineHinting.SMOOTH ? 39f / 64 : 1, out.coords[3] - out.coords[1]);
        }
    }

    /// Tight counters can prevent either stem from moving towards its neighbor.
    @Test void fractionalCounters() {
        var map = new CFFHintMap();
        map.reset(.01, 0, true);
        map.declare(0, new double[]{10, 60, 40, 60}, 4, true);
        assertEquals(60 * SCALE_10, map.mapY(70), 1e-6);
        assertEquals(2 - 60 * SCALE_10, map.mapY(110), 1e-6);
        assertEquals(2, map.mapY(170), 1e-6);
    }

    /// Reactivating a stem with different neighbors must preserve both fitted positions.
    @Test void stableMaskPositions() {
        var map = new CFFHintMap();
        var masks = java.lang.foreign.MemorySegment.ofArray(bytes(192, 64));
        map.reset(.01, 0, true);
        map.declare(0, new double[]{10, 60, 40, 60}, 4, true);
        map.mask(masks, 0);
        assertEquals(2 - 60 * SCALE_10, map.mapY(110), 1e-6);
        map.mask(masks, 1);
        assertEquals(2 - 60 * SCALE_10, map.mapY(110), 1e-6);
        map.reset(.01, 0, true);
        map.declare(0, new double[]{10, 60, 40, 60}, 4, true);
        map.mask(masks, 1);
        assertEquals(1, map.mapY(110), 1e-6);
    }

    /// Odd widths round symmetrically and retain their upper edge across mask changes.
    @Test void oddStemWidth() {
        var map = new CFFHintMap();
        var masks = java.lang.foreign.MemorySegment.ofArray(bytes(128, 0, 128));
        map.reset(.01, 0, true);
        map.declare(0, new double[]{10, 47}, 2, true);
        map.mask(masks, 0);
        double upper = (47 * 655 + 1) / 65536.0;
        assertEquals(0, map.mapY(10));
        assertEquals(upper, map.mapY(57));
        map.mask(masks, 1);
        assertEquals(.57, map.mapY(57), 1e-6);
        map.mask(masks, 2);
        assertEquals(0, map.mapY(10));
        assertEquals(upper, map.mapY(57));
    }

    /// A counter group constrains a later mask even if only its upper stem is drawn.
    @Test void counterMask() {
        byte[] code = bytes(149, 199, 179, 199, 18, 20, 192, 19, 64, 139, 247, 2, 21, 139, 199, 5);
        var font = CFFOutlineTest.face(true, cat(bytes(2, 0, 5, 0, 2, 150, 17), ints(0),
                CFFOutlineTest.index(true, code)));
        var out = new OutlineProbe();
        font.emitOutline(0, 10, false, OutlineHinting.SMOOTH, out);
        assertEquals(89f / 64, out.coords[1]);
        assertEquals(2, out.coords[3], 1e-5);
    }

    /// LanguageGroup 1 aligns the ideographic box even without explicit stem hints.
    @Test void ideographicBox() {
        var code = bytes(139, 28, 1, 124, 21, 149, 6);
        var face = CFFOutlineTest.face(true, cat(bytes(2, 0, 5, 0, 5, 156, 17, 142, 153, 18),
                ints(0), bytes(140, 12, 17), CFFOutlineTest.index(true, code)));
        var out = new OutlineProbe();
        face.emitOutline(0, 10, true, OutlineHinting.SMOOTH, out);
        assertEquals(-4, out.coords[1]);
        assertEquals(6f / 64, out.coords[2]);
        out.reset();
        face.emitOutline(0, 10, true, OutlineHinting.NONE, out);
        assertEquals(-3.8f, out.coords[1], 1e-5);
    }

    /// The fractional em boundary does not shift an interpolated point off the 16.16 grid.
    @Test void ideographicInterpolationPrecision() {
        var map = new CFFHintMap();
        map.reset(.014, 0, true);
        map.parameter(1217, new double[]{1}, 1);
        assertEquals(-2.5 + 370 * (983.0 / 65536), map.mapY(250));
    }

    /// Real blue zones take precedence over synthetic ideographic boundaries.
    @Test void ideographicZones() {
        var map = new CFFHintMap();
        map.reset(.01, 0, true);
        map.parameter(1217, new double[]{1}, 1);
        map.parameter(6, new double[]{-160, 10, 1080, 10}, 4);
        assertEquals(-1.5 + 500 * (721.0 / 65536), map.mapY(380), 1e-5);
        map.reset(.01, 0, true);
        map.parameter(1217, new double[]{1}, 1);
        map.parameter(6, new double[]{-10, 10, 700, 10}, 4);
        assertEquals(3.8, map.mapY(380), 1e-5);
        map.reset(.01, 0, true);
        assertEquals(3.8, map.mapY(380), 1e-5);
    }

    /// Replaces one charstring, including an implicit vertical stem before the first mask.
    @Test void masks() {
        byte[] code = bytes(179, 159, 18, 139, 149, 19, 128, 149, 179, 21,
                139, 159, 5, 19, 64, 149, 139, 5);
        var face = CFFOutlineTest.face(true, cat(bytes(2, 0, 5, 0, 2, 150, 17), ints(0),
                CFFOutlineTest.index(true, code)));
        var out = new OutlineProbe();
        assertTrue(face.hasNativeHints());
        face.emitOutline(0, 10, false, OutlineHinting.STRONG, out);
        assertEquals(.1f, out.coords[0]);
        assertEquals(0, out.coords[1]);
        assertEquals(1, out.coords[3]);
        assertEquals(.6f, out.coords[5]);
        out.reset();
        face.emitOutline(0, 10, false, OutlineHinting.SMOOTH, out);
        assertEquals(12f / 64, out.coords[3] - out.coords[1]);
        assertEquals(38f / 64, out.coords[5]);
        out.reset();
        face.emitOutline(0, 10, true, OutlineHinting.STRONG, out);
        assertEquals(-1, out.coords[3]);
        out.reset();
        face.emitOutline(0, 10, false, out);
        assertEquals(.4f, out.coords[1]);
    }

    /// Only the first zero-length line crosses a hint mask boundary.
    @Test void separatedLine() {
        byte[] code = bytes(179, 159, 18, 19, 128, 149, 179, 21, 139, 159, 5,
                19, 0, 139, 139, 139, 139, 149, 149, 5);
        var face = CFFOutlineTest.face(true, cat(bytes(2, 0, 5, 0, 2, 150, 17), ints(0),
                CFFOutlineTest.index(true, code)));
        var out = new OutlineProbe();
        face.emitOutline(0, 10, false, OutlineHinting.SMOOTH, out);
        assertEquals(8, out.used);
        assertEquals(12f / 64, out.coords[3]);
        assertEquals(38f / 64, out.coords[5]);
        assertEquals(44f / 64, out.coords[7]);
        out.reset();
        face.emitOutline(0, 10, false, OutlineHinting.NONE, out);
        assertEquals(6, out.used);
    }

    /// A final line uses the original move's fitted point, but a mid-contour return uses the active mask.
    @Test void returnToOrigin() {
        byte[] path = bytes(179, 159, 18, 19, 128, 149, 179, 21,
                159, 139, 139, 159, 5, 19, 0, 119, 119, 5);
        for (boolean more : new boolean[]{false, true}) {
            byte[] code = more ? cat(path, bytes(149, 139, 5)) : path;
            var face = CFFOutlineTest.face(true, cat(bytes(2, 0, 5, 0, 2, 150, 17), ints(0),
                    CFFOutlineTest.index(true, code)));
            var out = new OutlineProbe();
            face.emitOutline(0, 10, false, OutlineHinting.SMOOTH, out);
            assertEquals(1, out.contours);
            assertEquals(0, out.coords[1]);
            assertEquals(more ? 10 : 6, out.used);
            if (more) {
                assertEquals(25f / 64, out.coords[7]);
                assertEquals(12f / 64, out.coords[8]);
            }
        }
    }

    /// A mask change can collapse a line without changing the next relative origin.
    @Test void collapsedLine() {
        byte[] code = bytes(179, 159, 18, 19, 128, 149, 179, 21, 139, 159, 5,
                19, 0, 139, 179, 5, 149, 149, 5);
        var face = CFFOutlineTest.face(true, cat(bytes(2, 0, 5, 0, 2, 150, 17), ints(0),
                CFFOutlineTest.index(true, code)));
        var out = new OutlineProbe();
        face.emitOutline(0, 10, false, OutlineHinting.STRONG, out);
        assertEquals(6, out.used);
        assertEquals(1, out.coords[3]);
        assertEquals(1.1f, out.coords[5]);
        out.reset();
        face.emitOutline(0, 10, false, OutlineHinting.NONE, out);
        assertEquals(8, out.used);
        assertEquals(.6f, out.coords[3]);
        assertEquals(1, out.coords[5]);
    }

    /// Compact Type 2 subroutines inherit the active hint map and initial width.
    @Test void classic() {
        var face = CFFOutlineTest.classic(false);
        var out = new OutlineProbe();
        face.emitOutline(0, 10, false, OutlineHinting.STRONG, out);
        assertEquals(1.09f, out.coords[1], 1e-5);
        out.reset();
        face.emitOutline(0, 10, false, OutlineHinting.SMOOTH, out);
        assertEquals(12f / 64, out.coords[1]);
        assertEquals(3, out.curves);
    }

    /// A blended standard width changes the selected device stem weight.
    @Test void variablePrivateDict() {
        var b = variable();
        b.version = 0x4f54544f;
        b.tables.remove("glyf");
        b.tables.remove("loca");
        var regions = cat(words(store().length), store());
        var dict = bytes(204, 159, 140, 23, 10);
        var code = bytes(139, 209, 1, 139, 139, 21, 139, 209, 5);
        int p = 16 + regions.length;
        var table = cat(bytes(2, 0, 5, 0, 7, 139 + p + dict.length, 17, 155, 24,
                139 + dict.length, 139 + p, 18), ints(0), regions, dict, CFFOutlineTest.index(true, code));
        var font = FontFace.parse(b.put(TableTag.CFF2, table).build());
        var out = new OutlineProbe();
        font.emitOutline(0, 20, false, OutlineHinting.STRONG, out);
        assertEquals(1, out.coords[3]);
        out.reset();
        font.withVariations(VariationSetting.weight(800)).emitOutline(0, 20, false, OutlineHinting.STRONG, out);
        assertEquals(2, out.coords[3]);
    }

    /// Closely spaced stems must leave ink-free space even when rounded edges coincide.
    @Test void denseCounters() {
        var map = new CFFHintMap();
        map.reset(.01, 0);
        map.declare(0, new double[]{0, 60, 40, 60, 40, 60}, 6, true);
        assertEquals(1, map.mapY(60));
        assertTrue(map.mapY(60) < map.mapY(100));
        assertTrue(map.mapY(100) < map.mapY(160));
        assertTrue(map.mapY(160) < map.mapY(200));
        assertEquals(3, map.mapY(260));
    }

    /// An upper alignment zone takes precedence over a competing interior stem.
    @Test void blueCounter() {
        var map = new CFFHintMap();
        map.reset(.01, 0);
        map.parameter(6, new double[]{-10, 10, 200, 10}, 4);
        map.declare(0, new double[]{40, 70, 30, 60}, 4, true);
        assertEquals(2, map.mapY(200));
        assertEquals(1, map.mapY(140));
        assertTrue(map.mapY(110) < map.mapY(140));
    }

    /// Missing intermediate family zones cannot shift the pairing of later flat edges.
    @Test void familyAlignment() {
        var map = new CFFHintMap();
        map.reset(.02, 0);
        map.parameter(6, new double[]{-10, 10, 480, 10, 240, 10}, 6);
        map.parameter(8, new double[]{-10, 10, 720, 10}, 4);
        map.declare(0, new double[]{480, -20, 270, -20}, 4, true);
        assertEquals(10, map.mapY(480));
        assertEquals(14, map.mapY(730));
    }

    /// A family baseline can align a lower zone but must not create a false overshoot.
    @Test void familyOvershoot() {
        var map = new CFFHintMap();
        map.reset(.05, 0);
        map.parameter(7, new double[]{-25, 10}, 2);
        map.parameter(8, new double[]{-10, 10}, 2);
        map.declare(0, new double[]{6, -21}, 2, true);
        assertEquals(0, map.mapY(-15));
    }

    /// Blue overshoot suppression applies to both ghost directions. Excess hints disable fitting.
    @Test void ghosts() {
        var map = new CFFHintMap();
        map.reset(.02, 0);
        map.parameter(6, new double[]{-30, 30, 500, 30}, 4);
        map.declare(0, new double[]{-9, -21, 560, -20}, 4, true);
        assertEquals(0, map.mapY(-30));
        assertEquals(10, map.mapY(530));
        map.reset(.02, 0);
        map.parameter(6, new double[]{4}, 1);
        map.declare(0, new double[194], 194, true);
        assertEquals(.6, map.mapY(30));
    }
}
