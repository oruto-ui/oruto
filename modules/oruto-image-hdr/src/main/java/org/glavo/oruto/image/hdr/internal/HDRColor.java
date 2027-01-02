package org.glavo.oruto.image.hdr.internal;

import org.jetbrains.annotations.NotNullByDefault;

/// Color-space and binary16 conversion helpers for Radiance HDR codecs.
@NotNullByDefault
public final class HDRColor {
    /// Maximum finite IEEE 754 binary16 value.
    public static final float HALF_MAX = 65504.0f;
    /// IEEE 754 binary16 representation of {@code 1.0f}.
    public static final short HALF_ONE = 0x3C00;

    /// Utility class.
    private HDRColor() {}

    /// Clamps a linear floating-point channel to finite binary16 range and encodes it.
    /// Non-finite {@code NaN} values are mapped to {@code 0.0f}.
    public static short toHalf(float value) {
        if (Float.isNaN(value)) {
            return 0;
        }
        if (value > HALF_MAX) {
            return Float.floatToFloat16(HALF_MAX);
        }
        if (value < -HALF_MAX) {
            return Float.floatToFloat16(-HALF_MAX);
        }
        return Float.floatToFloat16(value);
    }

    /// Converts a linear sRGB channel clamped to {@code [0, 1]} into an sRGB byte in {@code 0..255}.
    public static byte linearToSRGBByte(float value) {
        if (!(value > 0.0f)) {
            return 0;
        }
        float clamped = Math.min(value, 1.0f);
        float srgb = clamped <= 0.0031308f
                ? clamped * 12.92f
                : (float) (1.055 * Math.pow(clamped, 1.0 / 2.4) - 0.055);
        int byteValue = Math.round(srgb * 255.0f);
        return (byte) Math.clamp(byteValue, 0, 255);
    }

    /// Converts a normalized sRGB channel in {@code [0, 1]} into linear light.
    public static float srgbToLinear(float value) {
        if (!(value > 0.0f)) {
            return 0.0f;
        }
        if (value <= 0.04045f) {
            return value / 12.92f;
        }
        return (float) Math.pow((value + 0.055) / 1.055, 2.4);
    }

    /// Sanitizes an input linear RGB channel for RGBE encoding, replacing negative and {@code NaN} values
    /// with zero and clamping positive infinity to {@link #HALF_MAX}.
    public static float sanitizePositive(float value) {
        if (!(value > 0.0f)) {
            return 0.0f;
        }
        return Float.isInfinite(value) ? HALF_MAX : value;
    }

    /// Packs three sanitized non-negative linear floats into a 4-byte RGBE tuple written into
    /// {@code rOut}, {@code gOut}, {@code bOut}, and {@code eOut} at {@code index}.
    public static void encodeRGBE(float r, float g, float b, byte[] rOut, byte[] gOut, byte[] bOut, byte[] eOut,
                                  int index) {
        float cr = sanitizePositive(r);
        float cg = sanitizePositive(g);
        float cb = sanitizePositive(b);
        float max = Math.max(cr, Math.max(cg, cb));
        if (max < 1e-32f) {
            rOut[index] = 0;
            gOut[index] = 0;
            bOut[index] = 0;
            eOut[index] = 0;
            return;
        }
        // frexp(max) has exponent = Math.getExponent(max) + 1 with mantissa in [0.5, 1.0).
        int exponent = Math.getExponent(max) + 1;
        int biased = exponent + 128;
        if (biased > 255) {
            rOut[index] = (byte) 255;
            gOut[index] = (byte) 255;
            bOut[index] = (byte) 255;
            eOut[index] = (byte) 255;
            return;
        }
        if (biased <= 0) {
            rOut[index] = 0;
            gOut[index] = 0;
            bOut[index] = 0;
            eOut[index] = 0;
            return;
        }
        // frexp(max) * 256 / max simplifies exactly to 2^(8 - exponent).
        float scale = Math.scalb(1.0f, 8 - exponent);
        rOut[index] = (byte) Math.min(255, (int) (cr * scale + 0.5f));
        gOut[index] = (byte) Math.min(255, (int) (cg * scale + 0.5f));
        bOut[index] = (byte) Math.min(255, (int) (cb * scale + 0.5f));
        eOut[index] = (byte) biased;
    }

    /// Converts linear CIE XYZ (D65) to linear sRGB red channel per IEC 61966-2-1.
    public static float xyzToSRGBRed(float x, float y, float z) {
        return 3.2404542f * x - 1.5371385f * y - 0.4985314f * z;
    }

    /// Converts linear CIE XYZ (D65) to linear sRGB green channel per IEC 61966-2-1.
    public static float xyzToSRGBGreen(float x, float y, float z) {
        return -0.9692660f * x + 1.8760108f * y + 0.0415560f * z;
    }

    /// Converts linear CIE XYZ (D65) to linear sRGB blue channel per IEC 61966-2-1.
    public static float xyzToSRGBBlue(float x, float y, float z) {
        return 0.0556434f * x - 0.2040259f * y + 1.0572252f * z;
    }
}
