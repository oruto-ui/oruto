package org.glavo.oruto.text.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.font.GlyphOutlineSink;
import org.glavo.oruto.text.ProceduralGlyphs;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Exhaustive terminal cell bounds and seam checks.
@NotNullByDefault
class ProceduralGlyphsTest implements GlyphOutlineSink {
    /// Contour counters and horizontal extent.
    private int moves, closes;
    /// Horizontal limits.
    private float left, right;

    /// Checks all intercepted scalars at fractional dimensions.
    @Test void cells() {
        for (int cp = 0; cp <= 0xe0b4; cp++) {
            boolean supported = cp >= 0x2500 && cp <= 0x259f || cp >= 0x2800 && cp <= 0x28ff
                    || cp >= 0xe0b0 && cp <= 0xe0b3;
            moves = closes = 0;
            left = 10.5f;
            right = 0;
            assertEquals(supported, ProceduralGlyphs.emit(cp, 10.5f, 18, 1.25f, this));
            assertEquals(moves, closes);
            if (cp >= 0x2800 && cp < 0x2900) assertEquals(Integer.bitCount(cp-0x2800), moves);
            else if (supported) assertTrue(moves > 0);
            if (cp == 0x2500) {
                assertEquals(0, left);
                assertEquals(10.5f+left, right);
            }
        }
    }

    /// Begins a closed fragment.
    public void moveTo(float x, float y) { moves++; lineTo(x,y); }
    /// Checks a point.
    public void lineTo(float x, float y) {
        assertTrue(x >= 0 && x <= 10.5f && y >= 0 && y <= 18);
        left = Math.min(x, left);
        right = Math.max(x, right);
    }
    /// Checks controls and end point.
    public void quadTo(float a, float b, float x, float y) { lineTo(a,b); lineTo(x,y); }
    /// Checks both controls.
    public void cubicTo(float a, float b, float c, float d, float x, float y) {
        lineTo(a,b);
        quadTo(c,d,x,y);
    }
    /// Completes a fragment.
    public void closePath() { closes++; }
}
