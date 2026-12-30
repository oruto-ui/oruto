package org.glavo.oruto.base.color;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Stateless, zero-allocation HDR tone-mapping, soft gamut-compression, and target-encoding helpers.
@NotNullByDefault
public final class ColorMapping {
    /// Rec.709 / sRGB luminance weights.
    private static final float LUMA_SRGB_R = 0.2126f;
    /// Rec.709 / sRGB green luminance weight.
    private static final float LUMA_SRGB_G = 0.7152f;
    /// Rec.709 / sRGB blue luminance weight.
    private static final float LUMA_SRGB_B = 0.0722f;
    /// Display P3 red luminance weight (D65).
    private static final float LUMA_P3_R = 0.22897f;
    /// Display P3 green luminance weight (D65).
    private static final float LUMA_P3_G = 0.69174f;
    /// Display P3 blue luminance weight (D65).
    private static final float LUMA_P3_B = 0.07929f;
    /// Rec.2020 red luminance weight.
    private static final float LUMA_REC2020_R = 0.2627f;
    /// Rec.2020 green luminance weight.
    private static final float LUMA_REC2020_G = 0.6780f;
    /// Rec.2020 blue luminance weight.
    private static final float LUMA_REC2020_B = 0.0593f;
    /// Nominal HLG peak luminance in nits for BT.2408 diffuse white alignment.
    private static final double HLG_NOMINAL_PEAK_NITS = 1000.0;

    /// Utility class.
    private ColorMapping() {}

    /// Applies tone mapping in place to unpremultiplied extended linear sRGB channels at {@code offset..offset+2}.
    public static void toneMapExtendedLinear(float[] rgba, int offset, float targetHeadroom,
                                             float contentPeak, ToneMappingMode mode) {
        Objects.checkFromIndexSize(offset, 3, rgba.length);
        Objects.requireNonNull(mode);
        float headroom = Math.max(1.0f, Float.isFinite(targetHeadroom) ? targetHeadroom : 1.0f);
        float r = rgba[offset];
        float g = rgba[offset + 1];
        float b = rgba[offset + 2];
        switch (mode) {
            case BT2408 -> {
                if (Float.isFinite(contentPeak) && contentPeak <= headroom) {
                    return;
                }
                // Preserve all SDR and wide-gamut colors with luminance at or below diffuse white bit-for-bit.
                float luma = LUMA_SRGB_R * r + LUMA_SRGB_G * g + LUMA_SRGB_B * b;
                if (!(luma > 1.0f)) {
                    return;
                }
                float mapped;
                if (headroom <= 1.0f) {
                    mapped = 1.0f;
                } else {
                    float d = luma - 1.0f;
                    float range = headroom - 1.0f;
                    mapped = 1.0f + range * (d / (d + range));
                }
                float scale = mapped / luma;
                rgba[offset] = r * scale;
                rgba[offset + 1] = g * scale;
                rgba[offset + 2] = b * scale;
            }
            case ACES_FILMIC -> {
                rgba[offset] = acesChannel(r, headroom);
                rgba[offset + 1] = acesChannel(g, headroom);
                rgba[offset + 2] = acesChannel(b, headroom);
            }
            case CLIP -> {
                if (r > headroom) rgba[offset] = headroom;
                if (g > headroom) rgba[offset + 1] = headroom;
                if (b > headroom) rgba[offset + 2] = headroom;
            }
        }
    }

    /// Evaluates the Narkowicz ACES filmic curve normalized to {@code headroom} while preserving negative inputs.
    private static float acesChannel(float value, float headroom) {
        if (!(value > 0f)) {
            return value;
        }
        float u = value / headroom;
        float mapped = (u * (2.51f * u + 0.03f)) / (u * (2.51f * u + 0.59f) + 0.14f);
        return Math.clamp(mapped, 0f, 1f) * headroom;
    }

    /// Smoothly desaturates out-of-gamut linear sRGB values toward their Rec.709 luminance axis inside [0, 1].
    public static void gamutMapToUnitCube(float[] rgb, int offset) {
        gamutMapToRange(rgb, offset, 1.0f, LUMA_SRGB_R, LUMA_SRGB_G, LUMA_SRGB_B);
    }

    /// Smoothly desaturates out-of-gamut linear RGB values toward a weighted luminance axis inside {@code [0, maxValue]}.
    public static void gamutMapToRange(float[] rgb, int offset, float maxValue,
                                       float lwR, float lwG, float lwB) {
        Objects.checkFromIndexSize(offset, 3, rgb.length);
        float limit = Math.max(0f, Float.isFinite(maxValue) ? maxValue : 1.0f);
        float r = Float.isFinite(rgb[offset]) ? rgb[offset] : 0f;
        float g = Float.isFinite(rgb[offset + 1]) ? rgb[offset + 1] : 0f;
        float b = Float.isFinite(rgb[offset + 2]) ? rgb[offset + 2] : 0f;
        if (r >= 0f && r <= limit && g >= 0f && g <= limit && b >= 0f && b <= limit) {
            return;
        }
        float luma = Math.clamp(lwR * r + lwG * g + lwB * b, 0f, limit);
        float t = 1.0f;
        t = tightenScale(t, r, luma, limit);
        t = tightenScale(t, g, luma, limit);
        t = tightenScale(t, b, luma, limit);
        rgb[offset] = Math.clamp(luma + t * (r - luma), 0f, limit);
        rgb[offset + 1] = Math.clamp(luma + t * (g - luma), 0f, limit);
        rgb[offset + 2] = Math.clamp(luma + t * (b - luma), 0f, limit);
    }

    /// Reduces the interpolation factor toward luminance so {@code channel} stays inside {@code [0, limit]}.
    private static float tightenScale(float t, float channel, float luma, float limit) {
        if (channel < 0f && luma > channel) {
            return Math.min(t, luma / (luma - channel));
        }
        if (channel > limit && channel > luma) {
            return Math.min(t, (limit - luma) / (channel - luma));
        }
        return t;
    }

    /// Tone-maps, gamut-maps, and encodes unpremultiplied extended linear sRGB to {@code target} at {@code offset}.
    public static void encodeExtendedLinearToTarget(float r, float g, float b, ColorSpace target,
                                                    float targetHeadroom, ToneMappingMode toneMapping,
                                                    ColorManagementPolicy policy, float[] out, int offset) {
        encodeExtendedLinearToTarget(r, g, b, target, targetHeadroom, Float.POSITIVE_INFINITY,
                Color.REFERENCE_SDR_WHITE_NITS, toneMapping, policy, out, offset);
    }

    /// Tone-maps, gamut-maps, and encodes unpremultiplied extended linear sRGB to {@code target} with explicit peak and white level.
    public static void encodeExtendedLinearToTarget(float r, float g, float b, ColorSpace target,
                                                    float targetHeadroom, float contentPeak,
                                                    float sdrWhiteNits, ToneMappingMode toneMapping,
                                                    ColorManagementPolicy policy, float[] out, int offset) {
        Objects.requireNonNull(target);
        Objects.requireNonNull(toneMapping);
        Objects.requireNonNull(policy);
        Objects.checkFromIndexSize(offset, 3, out.length);
        out[offset] = r;
        out[offset + 1] = g;
        out[offset + 2] = b;
        if (policy == ColorManagementPolicy.EXACT_BYPASS) {
            return;
        }
        float headroom = Math.max(1.0f, Float.isFinite(targetHeadroom) ? targetHeadroom : 1.0f);
        float whiteNits = Float.isFinite(sdrWhiteNits) && sdrWhiteNits > 0f
                ? sdrWhiteNits : Color.REFERENCE_SDR_WHITE_NITS;
        toneMapExtendedLinear(out, offset, headroom, contentPeak, toneMapping);
        float tr = out[offset], tg = out[offset + 1], tb = out[offset + 2];
        switch (target) {
            case SRGB -> {
                gamutMapToUnitCube(out, offset);
                out[offset] = Color.linearToSRGB(out[offset]);
                out[offset + 1] = Color.linearToSRGB(out[offset + 1]);
                out[offset + 2] = Color.linearToSRGB(out[offset + 2]);
            }
            case LINEAR_SRGB -> gamutMapToUnitCube(out, offset);
            case EXTENDED_LINEAR_SRGB -> {
                // Already extended linear sRGB after tone mapping.
            }
            case DISPLAY_P3 -> {
                Color.linearSRGBToDisplayP3(tr, tg, tb, out, offset);
                gamutMapToRange(out, offset, headroom, LUMA_P3_R, LUMA_P3_G, LUMA_P3_B);
                out[offset] = Color.linearToSRGB(out[offset]);
                out[offset + 1] = Color.linearToSRGB(out[offset + 1]);
                out[offset + 2] = Color.linearToSRGB(out[offset + 2]);
            }
            case REC2020 -> {
                Color.linearSRGBToRec2020(tr, tg, tb, out, offset);
                gamutMapToRange(out, offset, 1.0f, LUMA_REC2020_R, LUMA_REC2020_G, LUMA_REC2020_B);
                out[offset] = Color.linearToRec2020(out[offset]);
                out[offset + 1] = Color.linearToRec2020(out[offset + 1]);
                out[offset + 2] = Color.linearToRec2020(out[offset + 2]);
            }
            case REC2100_PQ -> {
                Color.linearSRGBToRec2020(tr, tg, tb, out, offset);
                float maxLinear = Math.min(headroom, Color.PQ_PEAK_NITS / whiteNits);
                gamutMapToRange(out, offset, maxLinear, LUMA_REC2020_R, LUMA_REC2020_G, LUMA_REC2020_B);
                out[offset] = Color.nitsToPq(out[offset] * whiteNits);
                out[offset + 1] = Color.nitsToPq(out[offset + 1] * whiteNits);
                out[offset + 2] = Color.nitsToPq(out[offset + 2] * whiteNits);
            }
            case REC2100_HLG -> {
                Color.linearSRGBToRec2020(tr, tg, tb, out, offset);
                float maxLinear = Math.min(headroom, (float) (HLG_NOMINAL_PEAK_NITS / whiteNits));
                gamutMapToRange(out, offset, maxLinear, LUMA_REC2020_R, LUMA_REC2020_G, LUMA_REC2020_B);
                double dr = Math.max(0.0, out[offset] * (whiteNits / HLG_NOMINAL_PEAK_NITS));
                double dg = Math.max(0.0, out[offset + 1] * (whiteNits / HLG_NOMINAL_PEAK_NITS));
                double db = Math.max(0.0, out[offset + 2] * (whiteNits / HLG_NOMINAL_PEAK_NITS));
                double yd = 0.2627 * dr + 0.6780 * dg + 0.0593 * db;
                // Inverse of nominal BT.2408 HLG OOTF (gamma 1.2 => inverse exponent (1 - 1.2) / 1.2 = -1/6).
                double invScale = yd > 0.0 ? Math.pow(yd, -1.0 / 6.0) : 0.0;
                out[offset] = Color.linearToHlg((float) (dr * invScale));
                out[offset + 1] = Color.linearToHlg((float) (dg * invScale));
                out[offset + 2] = Color.linearToHlg((float) (db * invScale));
            }
        }
    }
}
