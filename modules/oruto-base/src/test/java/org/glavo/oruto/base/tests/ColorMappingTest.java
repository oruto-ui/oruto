package org.glavo.oruto.base.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorMapping;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests PQ/HLG transfer functions, gamut matrix inverses, tone mapping, and soft gamut compression.
@NotNullByDefault
class ColorMappingTest {
    /// PQ transfer round-trips across the full [0, 10000] nit range and handles non-finite inputs safely.
    @Test
    void pqRoundTrip() {
        for (float nits : new float[]{0f, 0.001f, 0.1f, 10f, 80f, 100f, 203f, 400f, 1000f, 4000f, 10_000f}) {
            float signal = Color.nitsToPq(nits);
            assertTrue(signal >= 0f && signal <= 1f);
            float recovered = Color.pqToNits(signal);
            assertEquals(nits, recovered, Math.max(1e-3f, nits * 1e-5f));
        }
        assertEquals(0f, Color.pqToNits(Float.NaN));
        assertEquals(0f, Color.pqToNits(-0.5f));
        assertEquals(Color.PQ_PEAK_NITS, Color.pqToNits(1.5f));
        assertEquals(Color.PQ_PEAK_NITS, Color.pqToNits(Float.POSITIVE_INFINITY));
        assertEquals(0f, Color.nitsToPq(Float.NaN));
        assertEquals(0f, Color.nitsToPq(-5f));
        assertEquals(1f, Color.nitsToPq(20_000f));
        assertEquals(1f, Color.nitsToPq(Float.POSITIVE_INFINITY));
    }

    /// HLG and Rec.2020 transfer curves round-trip accurately and handle boundary values.
    @Test
    void hlgAndRec2020RoundTrip() {
        for (int i = 0; i <= 100; i++) {
            float x = i / 100f;
            assertEquals(x, Color.hlgToLinear(Color.linearToHlg(x)), 1e-5f);
            assertEquals(x, Color.rec2020ToLinear(Color.linearToRec2020(x)), 1e-5f);
        }
        assertEquals(0f, Color.hlgToLinear(Float.NaN));
        assertEquals(1f, Color.hlgToLinear(2f));
        assertEquals(0f, Color.linearToHlg(-1f));
        assertEquals(1f, Color.linearToHlg(2f));
        assertEquals(1.2f, Color.hlgSystemGamma(1000f), 1e-5f);
        // BT.2408 HLG diffuse white (0.75) maps to ~203 nits (1.0 in extended linear sRGB).
        Color hlgWhite = Color.of(ColorSpace.REC2100_HLG, 0.75f, 0.75f, 0.75f, 1f).toExtendedLinearSrgb();
        assertEquals(1.0f, hlgWhite.c0(), 5e-3f);
        assertEquals(1.0f, hlgWhite.c1(), 5e-3f);
        assertEquals(1.0f, hlgWhite.c2(), 5e-3f);
    }

    /// Forward and inverse Display P3 and Rec.2020 gamut matrices invert to within 1e-5.
    @Test
    void gamutMatrixRoundTrips() {
        float[] tmp = new float[5];
        float[] out = new float[5];
        float[][] samples = {
                {1f, 0f, 0f}, {0f, 1f, 0f}, {0f, 0f, 1f},
                {1f, 1f, 1f}, {0.2f, 0.7f, 0.4f}, {2.5f, 0.3f, 1.2f}, {-0.1f, 0.8f, 1.1f}
        };
        for (float[] s : samples) {
            Color.linearSrgbToDisplayP3(s[0], s[1], s[2], tmp, 1);
            Color.displayP3ToLinearSrgb(tmp[1], tmp[2], tmp[3], out, 1);
            assertEquals(s[0], out[1], 1e-5f);
            assertEquals(s[1], out[2], 1e-5f);
            assertEquals(s[2], out[3], 1e-5f);

            Color.linearSrgbToRec2020(s[0], s[1], s[2], tmp, 1);
            Color.rec2020ToLinearSrgb(tmp[1], tmp[2], tmp[3], out, 1);
            assertEquals(s[0], out[1], 1e-5f);
            assertEquals(s[1], out[2], 1e-5f);
            assertEquals(s[2], out[3], 1e-5f);
        }

        Color p3Red = Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f);
        assertEquals(p3Red, p3Red.toDisplayP3());
        Color roundTrip = p3Red.toExtendedLinearSrgb().toDisplayP3();
        assertEquals(1f, roundTrip.c0(), 1e-5f);
        assertEquals(0f, roundTrip.c1(), 1e-5f);
        assertEquals(0f, roundTrip.c2(), 1e-5f);

        Color pqWhite = Color.of(ColorSpace.REC2100_PQ, Color.nitsToPq(203f), Color.nitsToPq(203f), Color.nitsToPq(203f), 1f);
        Color pqLinear = pqWhite.toExtendedLinearSrgb();
        assertEquals(1f, pqLinear.c0(), 1e-4f);
        assertEquals(1f, pqLinear.c1(), 1e-4f);
        assertEquals(1f, pqLinear.c2(), 1e-4f);
        assertThrows(IllegalArgumentException.class, () -> pqWhite.toExtendedLinearSrgb(0f));
    }

    /// BT.2408 must preserve every SDR value in [0, 1] bit-for-bit across all target headrooms >= 1.0.
    @Test
    void bt2408IsBitExactIdentityOnSdr() {
        float[] px = new float[4];
        for (float headroom : new float[]{1.0f, 2.0f, 4.0f}) {
            for (int i = 0; i <= 255; i++) {
                float v = i / 255f;
                px[0] = v;
                px[1] = 1f - v;
                px[2] = v * 0.5f;
                px[3] = 1f;
                float r0 = px[0], g0 = px[1], b0 = px[2];
                ColorMapping.toneMapExtendedLinear(px, 0, headroom, 10.0f, ToneMappingMode.BT2408);
                assertEquals(Float.floatToRawIntBits(r0), Float.floatToRawIntBits(px[0]));
                assertEquals(Float.floatToRawIntBits(g0), Float.floatToRawIntBits(px[1]));
                assertEquals(Float.floatToRawIntBits(b0), Float.floatToRawIntBits(px[2]));
            }
        }
    }

    /// Highlights above diffuse white roll off monotonically within the target headroom.
    @Test
    void toneMappingModesRollOffMonotonically() {
        float[] px = new float[4];
        for (ToneMappingMode mode : ToneMappingMode.values()) {
            for (float headroom : new float[]{1.0f, 2.0f, 4.0f}) {
                float prev = -1f;
                for (float v = 1.0f; v <= 10.0f; v += 0.25f) {
                    px[0] = v;
                    px[1] = v;
                    px[2] = v;
                    px[3] = 1f;
                    ColorMapping.toneMapExtendedLinear(px, 0, headroom, 10.0f, mode);
                    assertTrue(Float.isFinite(px[0]));
                    assertTrue(px[0] <= headroom + 1e-5f, mode + " exceeded " + headroom + ": " + px[0]);
                    assertTrue(px[0] >= prev - 1e-6f, mode + " non-monotonic at " + v);
                    prev = px[0];
                }
            }
        }
    }

    /// Soft gamut mapping preserves luminance and compresses vivid wide-gamut primaries into [0, 1].
    @Test
    void softGamutMappingPreservesLuminance() {
        float[] out = new float[3];
        for (Color primary : new Color[]{
                Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f),
                Color.of(ColorSpace.DISPLAY_P3, 0f, 1f, 0f, 1f),
                Color.of(ColorSpace.REC2020, 1f, 0f, 0f, 1f),
                Color.of(ColorSpace.REC2020, 0f, 1f, 0f, 1f),
                Color.of(ColorSpace.REC2020, 0f, 0f, 1f, 1f)
        }) {
            Color lin = primary.toExtendedLinearSrgb();
            float srcLuma = 0.2126f * lin.c0() + 0.7152f * lin.c1() + 0.0722f * lin.c2();
            out[0] = lin.c0();
            out[1] = lin.c1();
            out[2] = lin.c2();
            ColorMapping.gamutMapToUnitCube(out, 0);
            for (float c : out) {
                assertTrue(Float.isFinite(c) && c >= 0f && c <= 1f);
            }
            float dstLuma = 0.2126f * out[0] + 0.7152f * out[1] + 0.0722f * out[2];
            assertEquals(srcLuma, dstLuma, 1e-4f);
        }
    }

    /// EXACT_BYPASS leaves channel values unmodified while MANAGED encodes target color spaces cleanly.
    @Test
    void policyAndTargetEncoding() {
        float[] out = new float[3];
        ColorMapping.encodeExtendedLinearToTarget(2.5f, -0.2f, 0.5f, ColorSpace.SRGB,
                1.0f, ToneMappingMode.BT2408, ColorManagementPolicy.EXACT_BYPASS, out, 0);
        assertArrayEquals(new float[]{2.5f, -0.2f, 0.5f}, out);

        ColorMapping.encodeExtendedLinearToTarget(1f, 1f, 1f, ColorSpace.REC2100_PQ,
                4.0f, ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED, out, 0);
        assertEquals(Color.nitsToPq(Color.REFERENCE_SDR_WHITE_NITS), out[0], 1e-4f);

        ColorMapping.encodeExtendedLinearToTarget(1f, 1f, 1f, ColorSpace.REC2100_HLG,
                4.0f, ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED, out, 0);
        assertEquals(0.75f, out[0], 5e-3f);
    }
}
