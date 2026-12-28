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
        int shift = Long.numberOfLeadingZeros(max(abs((long) x), abs((long) y))) - 34;
        long a = shift < 0 ? x >> -shift : (long) x << shift;
        long b = shift < 0 ? y >> -shift : (long) y << shift;
        long square = a * a + b * b, root = 1L << 31;
        for (long next = (root + square / root) >> 1; next < root; next = (root + square / root) >> 1)
            root = next;
        out[0] = ratio(a << 16, (int) root) / 4;
        out[1] = ratio(b << 16, (int) root) / 4;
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
