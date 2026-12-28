package org.glavo.oruto.base.color;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Unassociated RGB components with finite extended range and unit alpha.
/// Converting PQ or HLG requires a tone mapping policy and throws UnsupportedOperationException.
@NotNullByDefault
public record Color(ColorSpace space, float c0, float c1, float c2, float alpha) {
    /// Transparent black.
    public static final Color TRANSPARENT = srgb(0, 0, 0, 0);
    /// Opaque sRGB black.
    public static final Color BLACK = srgb(0, 0, 0);
    /// Opaque sRGB white.
    public static final Color WHITE = srgb(1, 1, 1);
    /// ITU-R BT.2408 reference diffuse SDR white luminance in cd/m^2 (nits).
    public static final float REFERENCE_SDR_WHITE_NITS = 203.0f;
    /// Peak absolute luminance of the SMPTE ST 2084 (PQ) transfer function in cd/m^2 (nits).
    public static final float PQ_PEAK_NITS = 10_000.0f;

    /// SMPTE ST 2084 exponent m1.
    private static final double PQ_M1 = 2610.0 / 16384.0;
    /// SMPTE ST 2084 exponent m2.
    private static final double PQ_M2 = (2523.0 / 4096.0) * 128.0;
    /// SMPTE ST 2084 constant c1.
    private static final double PQ_C1 = 3424.0 / 4096.0;
    /// SMPTE ST 2084 constant c2.
    private static final double PQ_C2 = (2413.0 / 4096.0) * 32.0;
    /// SMPTE ST 2084 constant c3.
    private static final double PQ_C3 = (2392.0 / 4096.0) * 32.0;
    /// ARIB STD-B67 / ITU-R BT.2100 HLG constant a.
    private static final double HLG_A = 0.17883277;
    /// ARIB STD-B67 / ITU-R BT.2100 HLG constant b.
    private static final double HLG_B = 0.28466892;
    /// ARIB STD-B67 / ITU-R BT.2100 HLG constant c.
    private static final double HLG_C = 0.55991073;
    /// Nominal reference peak luminance for BT.2408 HLG-to-SDR diffuse white mapping (203 nits at signal 0.75).
    private static final double HLG_NOMINAL_PEAK_NITS = 1000.0;

    /// Linear intensities indexed by unsigned sRGB code value.
    private static final float @Unmodifiable [] LINEAR = new float[256];

    static {
        for (int i = 0; i < LINEAR.length; i++) {
            LINEAR[i] = srgbToLinear(i / 255f);
        }
    }

    /// Cartesian perceptual coordinates.
    @NotNullByDefault
    public record Oklab(float l, float a, float b) {
    }

    /// Polar perceptual coordinates with hue in degrees.
    @NotNullByDefault
    public record Oklch(float l, float c, float hueDegrees) {
    }

    /// Requires an unsigned byte channel.
    private static int channel(int value) {
        if ((value & ~255) != 0) {
            throw new IllegalArgumentException("Channel outside 0..255");
        }
        return value;
    }

    /// Quantizes a unit channel with saturation.
    private static int quantize(float value) {
        return Math.round(Math.clamp(value, 0f, 1f) * 255);
    }

    /// Inverts the BT.2020 ten-bit transfer characteristic.
    private static double rec2020(float value) {
        double x = Math.abs(value);
        return Math.copySign(x < 0.081 ? x / 4.5 : Math.pow((x + 0.099) / 1.099, 1 / 0.45), value);
    }

    /// Decodes a signed ITU-R BT.2020 signal to linear light.
    public static float rec2020ToLinear(float signal) {
        return (float) rec2020(signal);
    }

    /// Encodes a signed linear-light value with the ITU-R BT.2020 OETF.
    public static float linearToRec2020(float linear) {
        double x = Math.abs(linear);
        return (float) Math.copySign(x < 0.018 ? x * 4.5 : 1.099 * Math.pow(x, 0.45) - 0.099, linear);
    }

    /// Decodes a normalized SMPTE ST 2084 (PQ) signal in [0, 1] to absolute luminance in nits [0, 10000].
    public static float pqToNits(float signal) {
        if (!(signal > 0f)) return 0f;
        if (signal >= 1f) return PQ_PEAK_NITS;
        double ep = Math.pow(signal, 1.0 / PQ_M2);
        double num = Math.max(ep - PQ_C1, 0.0);
        double den = PQ_C2 - PQ_C3 * ep;
        if (!(den > 0.0)) return PQ_PEAK_NITS;
        return (float) (PQ_PEAK_NITS * Math.pow(num / den, 1.0 / PQ_M1));
    }

    /// Encodes an absolute luminance in nits [0, 10000] to a normalized SMPTE ST 2084 (PQ) signal in [0, 1].
    public static float nitsToPq(float nits) {
        if (!(nits > 0f)) return 0f;
        if (nits >= PQ_PEAK_NITS) return 1f;
        double y = Math.pow(nits / PQ_PEAK_NITS, PQ_M1);
        return (float) Math.pow((PQ_C1 + PQ_C2 * y) / (1.0 + PQ_C3 * y), PQ_M2);
    }

    /// Applies the ARIB STD-B67 / ITU-R BT.2100 inverse HLG OETF mapping signal [0, 1] to scene-referred linear [0, 1].
    public static float hlgToLinear(float signal) {
        if (!(signal > 0f)) return 0f;
        if (signal >= 1f) return 1f;
        double e = signal;
        return (float) (e <= 0.5 ? (e * e) / 3.0 : (Math.exp((e - HLG_C) / HLG_A) + HLG_B) / 12.0);
    }

    /// Applies the ARIB STD-B67 / ITU-R BT.2100 forward HLG OETF mapping scene-referred linear [0, 1] to signal [0, 1].
    public static float linearToHlg(float linear) {
        if (!(linear > 0f)) return 0f;
        if (linear >= 1f) return 1f;
        double e = linear;
        return (float) (e <= 1.0 / 12.0 ? Math.sqrt(3.0 * e) : HLG_A * Math.log(12.0 * e - HLG_B) + HLG_C);
    }

    /// Computes the ITU-R BT.2100 HLG system OOTF gamma for a display peak luminance in nits.
    public static float hlgSystemGamma(float peakLuminanceNits) {
        double peak = Math.max(100.0, Float.isFinite(peakLuminanceNits) ? peakLuminanceNits : HLG_NOMINAL_PEAK_NITS);
        return (float) (1.2 + 0.42 * Math.log10(peak / HLG_NOMINAL_PEAK_NITS));
    }

    /// Transforms linear Display P3 RGB into linear sRGB using the D65 CSS Color 4 matrix.
    public static void displayP3ToLinearSrgb(float r, float g, float b, float[] out, int offset) {
        Objects.checkFromIndexSize(offset, 3, out.length);
        out[offset] = (float) (1.224940176 * r - 0.224940176 * g);
        out[offset + 1] = (float) (-0.042056955 * r + 1.042056955 * g);
        out[offset + 2] = (float) (-0.019637555 * r - 0.078636046 * g + 1.098273601 * b);
    }

    /// Transforms linear sRGB into linear Display P3 RGB using the exact inverse D65 matrix.
    public static void linearSrgbToDisplayP3(float r, float g, float b, float[] out, int offset) {
        Objects.checkFromIndexSize(offset, 3, out.length);
        out[offset] = (float) (0.822461969 * r + 0.177538031 * g);
        out[offset + 1] = (float) (0.033194199 * r + 0.966805801 * g);
        out[offset + 2] = (float) (0.017082791 * r + 0.072397441 * g + 0.910519768 * b);
    }

    /// Transforms linear Rec.2020 RGB into linear sRGB using the D65 CSS Color 4 matrix.
    public static void rec2020ToLinearSrgb(float r, float g, float b, float[] out, int offset) {
        Objects.checkFromIndexSize(offset, 3, out.length);
        out[offset] = (float) (1.660491002 * r - 0.587641139 * g - 0.072849863 * b);
        out[offset + 1] = (float) (-0.124550475 * r + 1.132899897 * g - 0.008349422 * b);
        out[offset + 2] = (float) (-0.018150763 * r - 0.100578898 * g + 1.118729661 * b);
    }

    /// Transforms linear sRGB into linear Rec.2020 RGB using the exact inverse D65 matrix.
    public static void linearSrgbToRec2020(float r, float g, float b, float[] out, int offset) {
        Objects.checkFromIndexSize(offset, 3, out.length);
        out[offset] = (float) (0.627403896 * r + 0.329283038 * g + 0.043313066 * b);
        out[offset + 1] = (float) (0.069097289 * r + 0.919540395 * g + 0.011362316 * b);
        out[offset + 2] = (float) (0.016391439 * r + 0.088013308 * g + 0.895595253 * b);
    }

    /// Validates component ranges.
    public Color {
        Objects.requireNonNull(space);
        if (!Float.isFinite(c0) || !Float.isFinite(c1) || !Float.isFinite(c2) || !(alpha >= 0 && alpha <= 1)) {
            throw new IllegalArgumentException("Invalid color components");
        }
    }

    /// Preserves the supplied space and channels.
    public static Color of(ColorSpace space, float c0, float c1, float c2, float alpha) {
        return new Color(space, c0, c1, c2, alpha);
    }

    /// Creates an sRGB color.
    public static Color srgb(float r, float g, float b, float a) {
        return of(ColorSpace.SRGB, r, g, b, a);
    }

    /// Creates opaque sRGB.
    public static Color srgb(float r, float g, float b) {
        return srgb(r, g, b, 1);
    }

    /// Creates sRGB from unsigned byte channels.
    public static Color srgb8(int r, int g, int b, int a) {
        return srgb(channel(r) / 255f, channel(g) / 255f, channel(b) / 255f, channel(a) / 255f);
    }

    /// Unpacks AARRGGBB.
    public static Color argb8(int argb) {
        return rgba8(Integer.rotateLeft(argb, 8));
    }

    /// Unpacks RRGGBBAA.
    public static Color rgba8(int rgba) {
        return srgb8(rgba >>> 24, rgba >>> 16 & 255, rgba >>> 8 & 255, rgba & 255);
    }

    /// Creates a linear-light sRGB color.
    public static Color linearSrgb(float r, float g, float b, float a) {
        return of(ColorSpace.LINEAR_SRGB, r, g, b, a);
    }

    /// Centers and scale factors for the power curve in 256 equal bins.
    @NotNullByDefault
    private static final class Decoding {
        /// Reciprocal shifted center followed by its linear intensity.
        static final double @Unmodifiable [] TERMS = new double[512];

        static {
            for (int i = 0; i < 256; i++) {
                double center = (i + 0.5) / 256 + 0.055;
                TERMS[2 * i] = 1 / center;
                TERMS[2 * i + 1] = Math.pow(center / 1.055, 2.4);
            }
        }

        /// No instances.
        private Decoding() {}
    }

    /// Decodes a signed IEC 61966-2-1 channel.
    public static float srgbToLinear(float c) {
        double x = Math.abs(c);
        if (x <= 0.04045) return (float) (c / 12.92);
        if (x == 1) return c;
        if (x < 1) {
            int index = 2 * (int) (x * 256);
            double u = (x - (index + 1) / 512.0) * Decoding.TERMS[index];
            // Expand (1 + u)^2.4 about the bin center. |u| < 0.021 bounds the
            // remainder below 0.001 float ulp. Resolve ambiguous rounding with pow.
            double scale = 1 + u * (2.4 + u * (1.68 + u * (0.224 - 0.0336 * u)));
            double linear = Decoding.TERMS[index + 1] * scale;
            float rounded = (float) linear;
            if (Math.abs(linear - rounded) < 0.498 * Math.ulp(rounded)) return Math.copySign(rounded, c);
        }
        return (float) Math.copySign(Math.pow((x + 0.055) / 1.055, 2.4), c);
    }

    /// Encodes a signed linear channel without clipping.
    public static float linearToSrgb(float c) {
        double x = Math.abs(c);
        return (float) Math.copySign(x <= 0.0031308 ? x * 12.92 : 1.055 * Math.pow(x, 1 / 2.4) - 0.055, c);
    }

    /// Decodes an unsigned sRGB byte.
    public static float srgb8ToLinear(int channel8) {
        return LINEAR[channel(channel8)];
    }

    /// Lazily decodes premultiplied sRGB input using its two original byte codes.
    @NotNullByDefault
    private static final class Premultiplied {
        /// Unassociated linear values for valid (alpha, color) pairs.
        static final float @Unmodifiable [] LINEAR = new float[255 * 256 / 2];

        static {
            for (int a = 1; a < 255; a++) {
                for (int c = 0; c <= a; c++) {
                    LINEAR[a * (a + 1) / 2 + c] = srgbToLinear((float) c / a);
                }
            }
        }

        /// No instances.
        private Premultiplied() {}
    }

    /// Decodes a premultiplied sRGB byte to unassociated linear light. Zero alpha yields black.
    /// Channel codes exceeding alpha saturate at white.
    public static float premultipliedSrgb8ToLinear(int channel8, int alpha8) {
        int alpha = channel(alpha8);
        int code = Math.min(channel(channel8), alpha);
        if (alpha == 255) return LINEAR[code];
        if (alpha == 0) return 0;
        return Premultiplied.LINEAR[alpha * (alpha + 1) / 2 + code];
    }

    /// Monotone byte transitions for the exact float transfer and rounding rules.
    @NotNullByDefault
    private static final class SrgbBytes {
        /// The maximum slope is 12.92 * 255, so a bin crosses at most one threshold.
        static final byte @Unmodifiable [] BASE = new byte[4096];
        /// Smallest input that advances past each output code.
        static final float @Unmodifiable [] NEXT = new float[256];

        static {
            for (int code = 0; code < 255; code++) {
                int low = 0, high = Float.floatToRawIntBits(1f);
                while (low < high) {
                    int mid = (low + high) >>> 1;
                    if (quantize(linearToSrgb(Float.intBitsToFloat(mid))) <= code) low = mid + 1;
                    else high = mid;
                }
                NEXT[code] = Float.intBitsToFloat(low);
            }
            NEXT[255] = Float.POSITIVE_INFINITY;
            int code = 0;
            for (int i = 0; i < BASE.length; i++) {
                if (i / 4096f >= NEXT[code]) code++;
                BASE[i] = (byte) code;
            }
        }

        /// No instances.
        private SrgbBytes() {}
    }

    /// Encodes and saturates to an unsigned byte.
    public static int linearToSrgb8(float c) {
        if (!(c > 0)) return 0;
        if (c >= 1) return 255;
        int code = SrgbBytes.BASE[(int) (c * 4096)] & 255;
        return c >= SrgbBytes.NEXT[code] ? code + 1 : code;
    }

    /// Lookup for non-unit output opacity, where byte transitions depend on alpha.
    @NotNullByDefault
    private static final class AssociatedBytes {
        /// Positive float bits of 2^-9, below the end of the linear toe.
        static final int FIRST = 0x3b000000;
        /// 128 interpolation segments per power of two up to 1.
        static final float @Unmodifiable [] CURVE = new float[9 * 128 + 1];

        static {
            for (int i = 0; i < CURVE.length; i++) CURVE[i] = linearToSrgb(Float.intBitsToFloat(FIRST + (i << 16)));
        }

        /// No instances.
        private AssociatedBytes() {}
    }

    /// Encodes a straight linear channel and premultiplies in sRGB before rounding.
    /// Both arguments are saturated to the unit interval.
    public static int linearToPremultipliedSrgb8(float c, float alpha) {
        if (!(c > 0) || !(alpha > 0)) return 0;
        if (alpha >= 1) return linearToSrgb8(c);
        if (c >= 1) return Math.round(alpha * 255);
        if (c <= 0.0031308) return Math.round((float) (c * 12.92) * alpha * 255);
        int bits = Float.floatToRawIntBits(c) - AssociatedBytes.FIRST;
        int index = bits >>> 16;
        float lo = AssociatedBytes.CURVE[index], hi = AssociatedBytes.CURVE[index + 1];
        float scaled = (lo + (hi - lo) * ((bits & 65535) / 65536f)) * alpha * 255;
        int result = Math.round(scaled);
        // The power curve's linear interpolation error is below 0.001 code, including the toe.
        // Evaluate near half-integers directly to preserve float rounding.
        return Math.abs(scaled - result) < 0.498f ? result : Math.round(linearToSrgb(c) * alpha * 255);
    }

    /// Converts D65 RGB primaries without gamut clipping.
    public Color toLinearSrgb() {
        return switch (space) {
            case LINEAR_SRGB -> this;
            case EXTENDED_LINEAR_SRGB -> linearSrgb(c0, c1, c2, alpha);
            case SRGB -> linearSrgb(srgbToLinear(c0), srgbToLinear(c1), srgbToLinear(c2), alpha);
            case DISPLAY_P3 -> {
                double r = srgbToLinear(c0), g = srgbToLinear(c1), b = srgbToLinear(c2);
                yield linearSrgb((float) (1.224940176 * r - 0.224940176 * g),
                        (float) (-0.042056955 * r + 1.042056955 * g),
                        (float) (-0.019637555 * r - 0.078636046 * g + 1.098273601 * b), alpha);
            }
            case REC2020 -> {
                double r = rec2020(c0), g = rec2020(c1), b = rec2020(c2);
                yield linearSrgb((float) (1.660491002 * r - 0.587641139 * g - 0.072849863 * b),
                        (float) (-0.124550475 * r + 1.132899897 * g - 0.008349422 * b),
                        (float) (-0.018150763 * r - 0.100578898 * g + 1.118729661 * b), alpha);
            }
            case REC2100_PQ, REC2100_HLG -> throw new UnsupportedOperationException("HDR tone mapping required");
        };
    }

    /// Converts to signed sRGB without clipping.
    public Color toSrgb() {
        if (space == ColorSpace.SRGB) {
            return this;
        }
        Color rgb = toLinearSrgb();
        return srgb(linearToSrgb(rgb.c0), linearToSrgb(rgb.c1), linearToSrgb(rgb.c2), alpha);
    }

    /// Converts any color space, including PQ and HLG, into extended linear sRGB where 1.0 equals 203 nits.
    public Color toExtendedLinearSrgb() {
        return toExtendedLinearSrgb(REFERENCE_SDR_WHITE_NITS);
    }

    /// Converts any color space, including PQ and HLG, into extended linear sRGB where 1.0 equals {@code sdrWhiteNits}.
    public Color toExtendedLinearSrgb(float sdrWhiteNits) {
        if (!Float.isFinite(sdrWhiteNits) || !(sdrWhiteNits > 0f)) {
            throw new IllegalArgumentException("SDR white luminance must be finite and positive");
        }
        return switch (space) {
            case EXTENDED_LINEAR_SRGB -> this;
            case SRGB, LINEAR_SRGB, DISPLAY_P3, REC2020 -> {
                Color rgb = toLinearSrgb();
                yield of(ColorSpace.EXTENDED_LINEAR_SRGB, rgb.c0, rgb.c1, rgb.c2, alpha);
            }
            case REC2100_PQ -> {
                double r = pqToNits(c0) / sdrWhiteNits;
                double g = pqToNits(c1) / sdrWhiteNits;
                double b = pqToNits(c2) / sdrWhiteNits;
                yield of(ColorSpace.EXTENDED_LINEAR_SRGB,
                        (float) (1.660491002 * r - 0.587641139 * g - 0.072849863 * b),
                        (float) (-0.124550475 * r + 1.132899897 * g - 0.008349422 * b),
                        (float) (-0.018150763 * r - 0.100578898 * g + 1.118729661 * b), alpha);
            }
            case REC2100_HLG -> {
                double sr = hlgToLinear(c0);
                double sg = hlgToLinear(c1);
                double sb = hlgToLinear(c2);
                double ys = 0.2627 * sr + 0.6780 * sg + 0.0593 * sb;
                // BT.2408 nominal HLG OOTF (gamma 1.2, peak 1000 nits) maps signal 0.75 to 203 nits.
                double scale = ys > 0.0 ? (HLG_NOMINAL_PEAK_NITS / sdrWhiteNits) * Math.pow(ys, 0.2) : 0.0;
                double r = sr * scale;
                double g = sg * scale;
                double b = sb * scale;
                yield of(ColorSpace.EXTENDED_LINEAR_SRGB,
                        (float) (1.660491002 * r - 0.587641139 * g - 0.072849863 * b),
                        (float) (-0.124550475 * r + 1.132899897 * g - 0.008349422 * b),
                        (float) (-0.018150763 * r - 0.100578898 * g + 1.118729661 * b), alpha);
            }
        };
    }

    /// Converts to signed Display P3 with the sRGB transfer curve without clipping.
    public Color toDisplayP3() {
        if (space == ColorSpace.DISPLAY_P3) {
            return this;
        }
        Color linear = toExtendedLinearSrgb();
        double r = linear.c0, g = linear.c1, b = linear.c2;
        float pr = (float) (0.822461969 * r + 0.177538031 * g);
        float pg = (float) (0.033194199 * r + 0.966805801 * g);
        float pb = (float) (0.017082791 * r + 0.072397441 * g + 0.910519768 * b);
        return of(ColorSpace.DISPLAY_P3, linearToSrgb(pr), linearToSrgb(pg), linearToSrgb(pb), alpha);
    }

    /// Returns OKLab coordinates independent of alpha.
    public Oklab toOklab() {
        return Objects.requireNonNull(convertOklab(null, 0));
    }

    /// Writes unassociated L, a, b at three consecutive offsets in the destination array.
    public void writeOklab(float[] destination, int offset) {
        Objects.checkFromIndexSize(offset, 3, destination.length);
        convertOklab(destination, offset);
    }

    /// Supplies either an immutable value or a caller-owned triplet.
    private @Nullable Oklab convertOklab(float @Nullable [] destination, int offset) {
        double r, g, b;
        if (space == ColorSpace.SRGB) {
            r = srgbToLinear(c0);
            g = srgbToLinear(c1);
            b = srgbToLinear(c2);
            if (!Double.isFinite(r) || !Double.isFinite(g) || !Double.isFinite(b)) {
                throw new IllegalArgumentException("Invalid color components");
            }
        } else {
            Color rgb = toLinearSrgb();
            r = rgb.c0;
            g = rgb.c1;
            b = rgb.c2;
        }
        double l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
        double m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
        double s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
        float lightness = (float) (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s);
        float greenRed = (float) (1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s);
        float blueYellow = (float) (0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s);
        if (destination == null) return new Oklab(lightness, greenRed, blueYellow);
        destination[offset] = lightness;
        destination[offset + 1] = greenRed;
        destination[offset + 2] = blueYellow;
        return null;
    }

    /// Maps OKLab coordinates to linear sRGB.
    public static Color oklab(float l, float a, float b, float alpha) {
        double x = l + 0.3963377774 * a + 0.2158037573 * b;
        double y = l - 0.1055613458 * a - 0.0638541728 * b;
        double z = l - 0.0894841775 * a - 1.2914855480 * b;
        x *= x * x;
        y *= y * y;
        z *= z * z;
        return linearSrgb((float) (4.0767416621 * x - 3.3077115913 * y + 0.2309699292 * z),
                (float) (-1.2684380046 * x + 2.6097574011 * y - 0.3413193965 * z),
                (float) (-0.0041960863 * x - 0.7034186147 * y + 1.7076147010 * z), alpha);
    }

    /// Returns OKLCH coordinates with nonnegative hue.
    public Oklch toOklch() {
        Oklab lab = toOklab();
        double hue = Math.toDegrees(Math.atan2(lab.b, lab.a));
        float hueDegrees = (float) ((hue + 360) % 360);
        if (hueDegrees >= 360f) hueDegrees = 0f;
        return new Oklch(lab.l, (float) Math.hypot(lab.a, lab.b), hueDegrees);
    }

    /// Maps polar OKLCH to linear sRGB.
    public static Color oklch(float l, float c, float hueDegrees, float alpha) {
        if (c < 0) {
            throw new IllegalArgumentException("Negative chroma");
        }
        double angle = Math.toRadians(hueDegrees);
        return oklab(l, (float) (c * Math.cos(angle)), (float) (c * Math.sin(angle)), alpha);
    }

    /// Interpolates OKLab coordinates and straight alpha independently, clamping alpha to [0, 1].
    public Color lerpOklab(Color other, float t) {
        Oklab a = toOklab(), b = other.toOklab();
        float blendedAlpha = alpha + (other.alpha - alpha) * t;
        float clampedAlpha = Float.isNaN(blendedAlpha) ? 0f : Math.clamp(blendedAlpha, 0f, 1f);
        return oklab(a.l + (b.l - a.l) * t, a.a + (b.a - a.a) * t, a.b + (b.b - a.b) * t, clampedAlpha);
    }

    /// Packs saturated sRGB as RRGGBBAA.
    public int toRgba8() {
        Color rgb = toSrgb();
        return quantize(rgb.c0) << 24 | quantize(rgb.c1) << 16 | quantize(rgb.c2) << 8 | quantize(alpha);
    }

    /// Packs saturated sRGB as AARRGGBB.
    public int toArgb8() {
        return Integer.rotateRight(toRgba8(), 8);
    }

    /// Premultiplies clipped sRGB by alpha before quantization.
    public int toPremultipliedRgba8() {
        Color rgb = toSrgb();
        return quantize(Math.clamp(rgb.c0, 0f, 1f) * alpha) << 24
                | quantize(Math.clamp(rgb.c1, 0f, 1f) * alpha) << 16
                | quantize(Math.clamp(rgb.c2, 0f, 1f) * alpha) << 8
                | quantize(alpha);
    }
}
