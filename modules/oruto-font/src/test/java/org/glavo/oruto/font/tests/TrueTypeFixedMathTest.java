package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.font.internal.hint.FixedMath.*;

/// Fixed-point sign, saturation and rounding boundaries.
@NotNullByDefault
final class TrueTypeFixedMathTest {
    /// Products keep low bits until the final symmetric rounding.
    @Test void products() {
        for (int sign : new int[]{-1, 1}) {
            assertEquals(sign, mulFix(sign, 32768));
            assertEquals(sign, mulDiv(sign, 3, 6));
            assertEquals(sign, mul26Dot6(sign, 32));
            assertEquals(21 * sign, div26Dot6(sign, 3));
            assertEquals(21845 * sign, divFix(sign, 3));
            assertEquals(4 * sign, dot2Dot14(4 * sign, 7, 16384, 0));
            assertEquals(sign * Integer.MAX_VALUE, divFix(sign, 0));
            assertEquals(sign * Integer.MAX_VALUE, mulDiv(sign, 2, 0));
        }
        assertEquals(Integer.MIN_VALUE, mulFix(Integer.MIN_VALUE, 65536));
        assertEquals(Integer.MAX_VALUE, mulDiv(Integer.MIN_VALUE, Integer.MIN_VALUE, 1));
        assertEquals(Integer.MAX_VALUE, divFix(Integer.MAX_VALUE, 1));
        assertEquals(Integer.MIN_VALUE, divFix(Integer.MIN_VALUE, 1));
    }

    /// Normalization retains precision on both tiny and extreme diagonals.
    @Test void vectors() {
        int[] out = new int[2];
        normalizeVector(0, 0, out);
        assertArrayEquals(new int[]{16384, 0}, out);
        for (int v : new int[]{1, 3, 4096, Integer.MAX_VALUE}) {
            normalizeVector(v, -v, out);
            assertArrayEquals(new int[]{11585, -11585}, out);
        }
        // One 2.14 unit changes a projected distance on a long diagonal.
        normalizeVector(16175, 3735, out);
        assertArrayEquals(new int[]{15963, 3686}, out);
        assertEquals(6, dot2Dot14(-174, 778, out[0], out[1]));
        normalizeVector(-16175, -3735, out);
        assertArrayEquals(new int[]{-15963, -3686}, out);
        normalizeVector(Integer.MIN_VALUE, 0, out);
        assertArrayEquals(new int[]{-16384, 0}, out);
    }

    /// Every rounding opcode preserves sign, including negative half pixels.
    @Test void rounding() {
        for (int s : new int[]{1, -1}) {
            assertEquals(64 * s, round(32 * s, 0x18, 0, 0, 0));
            assertEquals(32 * s, round(63 * s, 0x19, 0, 0, 0));
            assertEquals(64 * s, round(87 * s, 0x7d, 0, 0, 0));
            assertEquals(128 * s, round(87 * s, 0x7c, 0, 0, 0));
            assertEquals(96 * s, round(87 * s, 0x3d, 0, 0, 0));
            assertEquals(87 * s, round(87 * s, 0x7a, 0, 0, 0));
            assertEquals(80 * s, round(87 * s, 0x76, 64, 16, 32));
            assertEquals(90 * s, round(87 * s, 0x77, 45, 0, 22));
        }
    }
}
