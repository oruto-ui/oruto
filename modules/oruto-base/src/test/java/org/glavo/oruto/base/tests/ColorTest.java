package org.glavo.oruto.base.tests;

import org.glavo.oruto.base.color.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Transfer curves, color matrices and packing.
@NotNullByDefault
class ColorTest {
    /// The fast power curve must round identically to the signed analytic transfer.
    @Test
    void signedDecoding() {
        for (int i = -65536; i <= 65536; i++) {
            float c = i / 65536f;
            assertEquals(analytic(c), Color.srgbToLinear(c));
            assertEquals(analytic(Math.nextUp(c)), Color.srgbToLinear(Math.nextUp(c)));
            assertEquals(analytic(Math.nextDown(c)), Color.srgbToLinear(Math.nextDown(c)));
        }
        for (float c : new float[]{-0f, 0.04045f, Math.nextUp(0.04045f), -2f, 6f, Float.MAX_VALUE}) {
            assertEquals(analytic(c), Color.srgbToLinear(c));
        }
    }

    /// Signed reference curve, including extended channels.
    private static float analytic(float c) {
        double x = Math.abs(c);
        return (float) Math.copySign(x <= 0.04045 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4), c);
    }

    /// Every byte pair has the same result as unassociating before decoding.
    @Test
    void decodeAssociatedBytes() {
        for (int alpha = 0; alpha <= 255; alpha++) {
            for (int value = 0; value <= 255; value++) {
                float expected = alpha == 0 ? 0 : Color.srgbToLinear((float) Math.min(value, alpha) / alpha);
                assertEquals(expected, Color.premultipliedSrgb8ToLinear(value, alpha));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> Color.premultipliedSrgb8ToLinear(-1, 128));
        assertThrows(IllegalArgumentException.class, () -> Color.premultipliedSrgb8ToLinear(0, 256));
    }

    /// Quantization agrees with the analytic transfer on both sides of every byte transition.
    @Test
    void byteTransitions() {
        for (int code = 0; code < 255; code++) {
            float value = Color.srgbToLinear((code + 0.5f) / 255);
            int bits = Float.floatToRawIntBits(value);
            for (int i = bits - 32; i <= bits + 32; i++) {
                float c = Float.intBitsToFloat(i);
                assertEquals(Math.round(Color.linearToSrgb(c) * 255), Color.linearToSrgb8(c));
            }
        }
        for (int i = 0; i <= 65535; i++) {
            float c = i / 65535f;
            assertEquals(Math.round(Color.linearToSrgb(c) * 255), Color.linearToSrgb8(c));
        }
        assertEquals(0, Color.linearToSrgb8(Float.NaN));
        assertEquals(0, Color.linearToSrgb8(Float.NEGATIVE_INFINITY));
        assertEquals(255, Color.linearToSrgb8(Float.POSITIVE_INFINITY));
    }

    /// Exercises arbitrary opacities and rounding boundaries of every byte alpha.
    @Test
    void associatedTransfer() {
        for (int a = 1; a <= 255; a++) {
            float alpha = a / 255f;
            for (int code = 0; code < a; code++) {
                float v = Color.srgbToLinear((code + 0.5f) / a);
                int bits = Float.floatToRawIntBits(v);
                for (int j = -3; j <= 3; j++) {
                    float c = Float.intBitsToFloat(bits + j);
                    assertEquals(Math.round(Color.linearToSrgb(c) * alpha * 255),
                            Color.linearToPremultipliedSrgb8(c, alpha));
                }
            }
        }
        var random = new java.util.Random(8721);
        for (int i = 0; i < 400000; i++) {
            float alpha = random.nextFloat(), c = random.nextFloat();
            assertEquals(Math.round(Color.linearToSrgb(c) * alpha * 255), Color.linearToPremultipliedSrgb8(c, alpha));
        }
    }

    /// All unsigned byte values round-trip exactly.
    @Test
    void transfer() {
        assertEquals(0.21404114, Color.srgbToLinear(0.5f), 1e-7);
        assertEquals(0.73535698, Color.linearToSrgb(0.5f), 1e-7);
        assertEquals(0.04 / 12.92, Color.srgbToLinear(0.04f), 1e-9);
        assertEquals(-0.002 * 12.92, Color.linearToSrgb(-0.002f), 1e-8);
        for (int i = 0; i < 256; i++) {
            float c = i / 255f;
            assertEquals(Color.srgbToLinear(c), Color.srgb8ToLinear(i));
            assertEquals(i, Color.linearToSrgb8(Color.srgb8ToLinear(i)));
            assertEquals(-c, Color.linearToSrgb(Color.srgbToLinear(-c)), 1e-6);
        }
    }

    /// Red matches the published OKLab coordinates.
    @Test
    void perceptual() {
        var red = Color.srgb(1, 0, 0);
        var lab = red.toOklab();
        assertEquals(0.62795536, lab.l(), 1e-6);
        assertEquals(0.22486306, lab.a(), 1e-6);
        assertEquals(0.1258463, lab.b(), 1e-6);
        assertEquals(29.2339, red.toOklch().hueDegrees(), 1e-3);
        for (var color : new Color[]{red, Color.WHITE, Color.srgb(0, 1, 0), Color.srgb(0.3f, 0.2f, 0.9f)}) {
            var a = color.toOklab();
            var b = color.toOklch();
            for (var result : new Color[]{Color.oklab(a.l(), a.a(), a.b(), 1),
                    Color.oklch(b.l(), b.c(), b.hueDegrees(), 1)}) {
                assertEquals(color.c0(), result.toSrgb().c0(), 4e-6);
                assertEquals(color.c1(), result.toSrgb().c1(), 4e-6);
                assertEquals(color.c2(), result.toSrgb().c2(), 4e-6);
            }
        }
        assertEquals(0.5, Color.BLACK.lerpOklab(Color.WHITE, 0.5f).toOklab().l(), 1e-6);
        var hue = Color.oklab(0.5f, 1.0f, -1e-7f, 1f).toOklch().hueDegrees();
        assertTrue(hue >= 0f && hue < 360f, "Expected hue in [0, 360), got " + hue);
    }

    /// Direct sRGB conversion preserves the intermediate float precision and range checks.
    @Test
    void directOklab() {
        for (int i = -128; i <= 384; i++) {
            var color = Color.srgb(i / 255f, (255 - i) / 255f, i / 257f, 0.6f);
            assertEquals(color.toLinearSrgb().toOklab(), color.toOklab());
        }
        assertThrows(IllegalArgumentException.class, () -> Color.srgb(Float.MAX_VALUE, 0, 0).toOklab());
    }

    /// Writing a triplet changes only its destination channels.
    @Test
    void oklabStorage() {
        var data = new float[]{2, 0, 0, 0, -2};
        for (ColorSpace space : new ColorSpace[]{ColorSpace.SRGB, ColorSpace.LINEAR_SRGB,
                ColorSpace.DISPLAY_P3, ColorSpace.EXTENDED_LINEAR_SRGB, ColorSpace.REC2020}) {
            var color = Color.of(space, 0.1f, 0.3f, 1.02f, 0.42f);
            var lab = color.toOklab();
            color.writeOklab(data, 1);
            assertArrayEquals(new float[]{2, lab.l(), lab.a(), lab.b(), -2}, data);
        }
        assertThrows(IndexOutOfBoundsException.class, () -> Color.WHITE.writeOklab(data, 3));
        assertThrows(IndexOutOfBoundsException.class, () -> Color.WHITE.writeOklab(data, -1));
    }

    /// Conversion leaves out-of-gamut values unclipped until packing.
    @Test
    void spacesAndPacking() {
        assertThrows(IllegalArgumentException.class, () -> new Cicp(256, 1, 0, true));
        assertEquals(Cicp.REC2100_PQ, ColorSpace.REC2100_PQ.cicp());
        assertEquals(1.22494018, Color.of(ColorSpace.DISPLAY_P3, 1, 0, 0, 1).toLinearSrgb().c0(), 1e-6);
        assertEquals(-0.12455048, Color.of(ColorSpace.REC2020, 1, 0, 0, 1).toLinearSrgb().c1(), 1e-6);
        assertTrue(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, -1, 0, 0, 1).toSrgb().c0() < 0);
        assertThrows(UnsupportedOperationException.class, () -> Color.of(ColorSpace.REC2100_PQ, 0, 0, 0, 1).toSrgb());
        var color = Color.srgb8(255, 128, 0, 128);
        assertEquals(0xff800080, color.toRgba8());
        assertEquals(0x80ff8000, color.toArgb8());
        assertEquals(0x80400080, color.toPremultipliedRgba8());
        assertEquals(color, Color.argb8(color.toArgb8()));
        assertEquals(color, Color.rgba8(color.toRgba8()));
    }
}
