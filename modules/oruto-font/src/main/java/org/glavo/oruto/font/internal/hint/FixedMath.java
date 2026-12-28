package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.Math.*;

/// Integer conversions between design units, 26.6 distances and normalized 2.14 vectors.
@NotNullByDefault
public final class FixedMath {
    /// No instances.
    private FixedMath() {}

    /// Rounds ties away from zero and saturates unrepresentable ratios.
    private static int ratio(long n, int d) {
        boolean negative = (n < 0) != (d < 0);
        long divisor = abs((long) d);
        long magnitude = d == 0 ? Integer.MAX_VALUE : (abs(n) + divisor / 2) / divisor;
        return clamp(negative ? -magnitude : magnitude, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    /// Multiplies by a 16.16 factor.
    public static int mulFix(int a, int b) { return ratio((long) a * b, 65536); }

    /// Computes a 16.16 ratio.
    public static int divFix(int a, int b) { return ratio((long) a << 16, b); }

    /// Multiplies before dividing to preserve precision.
    public static int mulDiv(int a, int b, int c) { return ratio((long) a * b, c); }

    /// Multiplies two 26.6 distances.
    public static int mul26Dot6(int a, int b) { return ratio((long) a * b, 64); }

    /// Divides 26.6 distances with truncation as required by DIV.
    public static int div26Dot6(int a, int b) {
        return b == 0 ? ratio(a, 0) : clamp(((long) a << 6) / b, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    /// Converts font units to 26.6 coordinates.
    public static int scaleFUnit(int value, int scale) { return mulFix(value, scale); }

    /// Projects a distance onto a 2.14 axis.
    public static int dot2Dot14(int x, int y, int px, int py) {
        return ratio((long) x * px + (long) y * py, 16384);
    }

    /// Normalizes with extra precision for short vectors, using +X for coincident points.
    public static void normalizeVector(int x, int y, int[] out) {
        if ((x | y) == 0) {
            out[0] = 16384;
            out[1] = 0;
            return;
        }
        long ax = abs((long) x), ay = abs((long) y);
        if (ax == 0 || ay == 0) {
            out[0] = Integer.signum(x) * 16384;
            out[1] = Integer.signum(y) * 16384;
            return;
        }

        // Scale the octagonal length estimate to within a third of unity in 16.16.
        long estimate = max(ax, ay) + min(ax, ay) / 2;
        int exponent = Long.numberOfLeadingZeros(estimate) - 47;
        if (shift(estimate, exponent) >= 87381) exponent--;
        long scaledX = shift(ax, exponent), scaledY = shift(ay, exponent);
        long length = exponent > 0 ? max(scaledX, scaledY) + min(scaledX, scaledY) / 2 : shift(estimate, exponent);
        // Solve for the reciprocal in 16.16 using quantized Newton corrections.
        // Flooring each component before measuring the residual matters for oblique projections.
        long reciprocal = 131072 - length;
        for (int i = 0; i < 16; i++) {
            long u = scaledX * reciprocal >> 16;
            long v = scaledY * reciprocal >> 16;
            long residual = (1L << 32) - u * u - v * v;
            if (residual <= 0) break;
            long increment = (residual >> 9) * (reciprocal >> 8) >> 16;
            if (increment == 0) break;
            reciprocal += increment;
        }
        out[0] = Integer.signum(x) * (int) (scaledX * reciprocal >> 18);
        out[1] = Integer.signum(y) * (int) (scaledY * reciprocal >> 18);
    }

    /// Applies a signed binary exponent to an unsigned magnitude.
    private static long shift(long value, int exponent) {
        return exponent < 0 ? value >> -exponent : value << exponent;
    }

    /// Applies the selected rounding opcode to a signed 26.6 distance.
    public static int round(int value, int mode, int period, int phase, int threshold) {
        long v = abs((long) value);
        long result = switch (mode) {
            case 0x18 -> (v + 32) & ~63L;
            case 0x19 -> (v & ~63L) + 32;
            case 0x3d -> (v + 16) & ~31L;
            case 0x7c -> (v + 63) & ~63L;
            case 0x7d -> v & ~63L;
            case 0x76, 0x77 -> max(0, (v - phase + threshold) / max(1, period)) * period + phase;
            default -> v;
        };
        return clamp(value < 0 ? -result : result, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }
}
