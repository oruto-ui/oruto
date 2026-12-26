package org.glavo.oruto.text;

import org.glavo.oruto.font.GlyphOutlineSink;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Cell-local terminal contours, measured from the upper left corner.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ProceduralGlyphs {
    /// Two bits per arm in left, right, up, down order. Values denote absent, light, heavy and double.
    private static final int @Unmodifiable [] ARMS = {
            0x05, 0x0a, 0x50, 0xa0, 0x05, 0x0a, 0x50, 0xa0, 0x15, 0x2a, 0x50, 0xa0, 0x44, 0x48, 0x84, 0x88,
            0x41, 0x42, 0x81, 0x82, 0x14, 0x18, 0x24, 0x28, 0x11, 0x12, 0x21, 0x22, 0x54, 0x58, 0x64, 0x94,
            0xa4, 0x68, 0x98, 0xa8, 0x51, 0x52, 0x61, 0x91, 0xa1, 0x62, 0x92, 0xa2, 0x45, 0x46, 0x49, 0x4a,
            0x85, 0x86, 0x89, 0x8a, 0x15, 0x16, 0x19, 0x1a, 0x25, 0x26, 0x29, 0x2a, 0x55, 0x56, 0x59, 0x5a,
            0x65, 0x95, 0xa5, 0x66, 0x69, 0x96, 0x99, 0x6a, 0x9a, 0xa6, 0xa9, 0xaa, 0x05, 0x0a, 0x50, 0xa0,
            0x0f, 0xf0, 0x4c, 0xc4, 0xcc, 0x43, 0xc1, 0xc3, 0x1c, 0x34, 0x3c, 0x13, 0x31, 0x33, 0x5c, 0xf4,
            0xfc, 0x53, 0xf1, 0xf3, 0x4f, 0xc5, 0xcf, 0x1f, 0x35, 0x3f, 0x5f, 0xf5, 0xff, 0x44, 0x41, 0x11,
            0x14, 0x15, 0x15, 0x00, 0x01, 0x10, 0x04, 0x40, 0x02, 0x20, 0x08, 0x80, 0x09, 0x90, 0x06, 0x60
    };
    /// Quadrant masks in reading order.
    private static final int @Unmodifiable [] QUADRANTS = {4, 8, 1, 13, 9, 7, 11, 2, 6, 14};

    /// No instances.
    private ProceduralGlyphs() { }

    /// Whether this scalar has a terminal-cell representation.
    public static boolean isProcedural(int cp) {
        return cp >= 0x2500 && cp <= 0x259f || cp >= 0x2800 && cp <= 0x28ff || cp >= 0xe0b0 && cp <= 0xe0b3;
    }

    /// Emits closed contours. The blank Braille cell succeeds without emitting ink.
    public static boolean emit(int cp, float w, float h, float thickness, GlyphOutlineSink sink) {
        if (!isProcedural(cp)) return false;
        if (!(w > 0 && h > 0 && thickness > 0 && Float.isFinite(w) && Float.isFinite(h)
                && Float.isFinite(thickness))) throw new IllegalArgumentException("Invalid cell");
        float t = Math.min(thickness, Math.min(w, h)/3);
        if (cp >= 0xe0b0) {
            float x = cp < 0xe0b2 ? 0 : w, tip = w-x;
            sink.moveTo(x, 0);
            sink.lineTo(tip, h/2);
            sink.lineTo(x, h);
            if ((cp & 1) != 0) {
                sink.lineTo(x, h-t);
                sink.lineTo(tip == 0 ? t : w-t, h/2);
                sink.lineTo(x, t);
            }
            sink.closePath();
        } else if (cp >= 0x2800) {
            float r = Math.min(w/5, h/10);
            for (int i = 0; i < 8; i++) {
                if ((cp & (1 << i)) == 0) continue;
                float x = w * (i < 3 || i == 6 ? 0.25f : 0.75f);
                float y = h * (((i < 6 ? i % 3 : 3) + 0.5f)/4);
                rect(sink, x-r, y-r, x+r, y+r);
            }
        } else if (cp >= 0x2580) blocks(cp-0x2580, w, h, sink);
        else box(cp-0x2500, w, h, t, sink);
        return true;
    }

    /// Fractional, shaded and quadrant blocks.
    private static void blocks(int k, float w, float h, GlyphOutlineSink s) {
        if (k == 0) rect(s, 0, 0, w, h/2);
        else if (k <= 8) rect(s, 0, h*((8-k)/8f), w, h);
        else if (k <= 15) rect(s, 0, 0, w*((16-k)/8f), h);
        else if (k == 16) rect(s, w/2, 0, w, h);
        else if (k <= 19) {
            for (int y = 0; y < 8; y++) for (int x = 0; x < 4; x++) {
                if (((x+y*2)&3) < k-16) rect(s, w*(x/4f), h*(y/8f), w*((x+1)/4f), h*((y+1)/8f));
            }
        } else if (k == 20) rect(s, 0, 0, w, h/8);
        else if (k == 21) rect(s, w*0.875f, 0, w, h);
        else for (int i = 0; i < 4; i++) {
            if ((QUADRANTS[k-22] & (1 << i)) == 0) continue;
            float x = (i%2)*w/2, y = (i/2)*h/2;
            rect(s, x, y, x+w/2, y+h/2);
        }
    }

    /// Connects weighted arms at the cell center.
    private static void box(int k, float w, float h, float t, GlyphOutlineSink s) {
        if (k >= 113 && k <= 115) {
            if (k != 113) diagonal(s, w, h, t, false);
            if (k != 114) diagonal(s, w, h, t, true);
            return;
        }
        if (k >= 4 && k < 12 || k >= 76 && k < 80) {
            int count = k < 8 ? 3 : k < 12 ? 4 : 2;
            float r = (k%2+1)*t/2;
            for (int i = 0; i < count; i++) {
                float a = (i+0.12f)/count, b = (i+0.88f)/count;
                if ((k & 2) == 0) rect(s, a*w, h/2-r, b*w, h/2+r);
                else rect(s, w/2-r, a*h, w/2+r, b*h);
            }
            return;
        }
        if (k >= 109 && k <= 112) {
            float dx = k == 109 || k == 112 ? 1 : -1;
            float dy = k <= 110 ? 1 : -1;
            float x = w/2, y = h/2, r = Math.min(x,y)-t/2;
            s.moveTo(x+dx*x, y-dy*t/2);
            s.lineTo(x+dx*r, y-dy*t/2);
            s.quadTo(x-dx*t/2, y-dy*t/2, x-dx*t/2, y+dy*r);
            s.lineTo(x-dx*t/2, y+dy*y);
            s.lineTo(x+dx*t/2, y+dy*y);
            s.lineTo(x+dx*t/2, y+dy*r);
            s.quadTo(x+dx*t/2, y+dy*t/2, x+dx*r, y+dy*t/2);
            s.lineTo(x+dx*x, y+dy*t/2);
            s.closePath();
            return;
        }
        int arms = ARMS[k];
        for (int i = 0; i < 4; i++) {
            int style = (arms >> (2*i)) & 3;
            if (style == 0) continue;
            float r = style == 2 ? t : t/2;
            for (int j = style == 3 ? -1 : 0; j <= (style == 3 ? 1 : 0); j += 2) {
                float x = w/2, y = h/2;
                if (i < 2) y += j*t;
                else x += j*t;
                float overlap = r;
                if (style == 3) {
                    // Join outer rails at the far corner, inner rails at the near corner.
                    int perpendicular = i < 2 ? arms >> 4 : arms & 15;
                    if (perpendicular == 3) overlap += j*t;
                    if (perpendicular == 12) overlap -= j*t;
                }
                switch (i) {
                    case 0 -> rect(s, 0, y-r, x+overlap, y+r);
                    case 1 -> rect(s, x-overlap, y-r, w, y+r);
                    case 2 -> rect(s, x-r, 0, x+r, y+overlap);
                    default -> rect(s, x-r, y-overlap, x+r, h);
                }
            }
        }
    }

    /// Diagonal clipped at the two corners.
    private static void diagonal(GlyphOutlineSink s, float w, float h, float t, boolean rising) {
        s.moveTo(0, rising ? h-t : 0);
        s.lineTo(rising ? w-t : t, 0);
        s.lineTo(w, rising ? 0 : h-t);
        s.lineTo(w, rising ? t : h);
        s.lineTo(rising ? t : w-t, h);
        s.lineTo(0, rising ? h : t);
        s.closePath();
    }

    /// Emits a clockwise cell fragment.
    private static void rect(GlyphOutlineSink s, float x, float y, float r, float b) {
        s.moveTo(x, y);
        s.lineTo(r, y);
        s.lineTo(r, b);
        s.lineTo(x, b);
        s.closePath();
    }
}
