package org.glavo.oruto.terminal;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.jetbrains.annotations.NotNullByDefault;

/// Font-independent line and block graphics. Adjacent cells share rounded physical edges.
@NotNullByDefault
final class TerminalGlyphs {
    /// Left, right, up and down strokes for U+2500 through U+257F. Each is absent, thin, heavy or double.
    private static final String ARMS =
            "11002200001100221100220000110022" +
            "11002200001100220101020101020202" +
            "10012001100220020110021001200220" +
            "10102010102020200111021101210112" +
            "01220221021202221011201110211012" +
            "10222021201220221101210112012201" +
            "11022102120222021110211012102210" +
            "11202120122022201111211112112211" +
            "11211112112221211221211212122221" +
            "22122122122222221100220000110022" +
            "33000033030101030303300110033003" +
            "03100130033030101030303003110133" +
            "03333011103330333301110333033310" +
            "11303330331111333333010110011010" +
            "01101110111000001000001001000001" +
            "20000020020000021200001221000021";

    /// Quadrant masks in reading order for U+2596 through U+259F.
    private static final String QUADRANTS = "481D97B26E";

    /// No retained drawing state.
    private TerminalGlyphs() {}

    /// Aligns a logical coordinate to a device edge.
    static float snap(float value, float scale) { return Math.round(value * scale) / scale; }

    /// Draws a glyph from its shared snapped boundaries.
    static void draw(Canvas canvas, Brush ink, int cp, float x, float y, float right, float bottom, float scale) {
        float l = snap(x, scale), t = snap(y, scale), r = snap(right, scale), b = snap(bottom, scale);
        if (r <= l || b <= t) return;
        if (cp >= 0x2580) {
            block(canvas, ink, cp, l, t, r, b, scale);
            return;
        }
        float pixel = Math.max(1, Math.round((b - t) * scale / 16)) / scale;
        float mx = snap((l + r - pixel) / 2, scale), my = snap((t + b - pixel) / 2, scale);
        if (cp >= 0x2571 && cp <= 0x2573) {
            var path = Path.builder();
            if (cp != 0x2572) {
                path.moveTo(l, b);
                path.lineTo(r, t);
            }
            if (cp != 0x2571) {
                path.moveTo(l, t);
                path.lineTo(r, b);
            }
            canvas.strokePath(path.build(), Stroke.width(pixel), ink);
            return;
        }
        int base = (cp - 0x2500) * 4;
        if (cp >= 0x256D && cp <= 0x2570) {
            float cx = mx + pixel / 2, cy = my + pixel / 2;
            float edgeX = ARMS.charAt(base) == '0' ? r : l;
            float edgeY = ARMS.charAt(base + 2) == '0' ? b : t;
            var arc = Path.builder();
            arc.moveTo(edgeX, cy);
            arc.quadTo(cx, cy, cx, edgeY);
            canvas.strokePath(arc.build(), Stroke.width(pixel), ink);
            return;
        }
        if (cp >= 0x2504 && cp <= 0x250B || cp >= 0x254C && cp <= 0x254F) {
            int n = cp >= 0x254C ? 2 : cp < 0x2508 ? 3 : 4;
            float weight = (1 + (cp & 1)) * pixel;
            boolean horizontal = (cp & 2) == 0;
            float length = (horizontal ? r - l : b - t) / n;
            for (int i = 0; i < n; i++) {
                float start = snap((i + .12f) * length, scale);
                float end = snap((i + .88f) * length, scale);
                canvas.fillRect(horizontal ? new Rect(l + start, my, end - start, weight)
                        : new Rect(mx, t + start, weight, end - start), ink);
            }
            return;
        }
        for (int i = 0; i < 4; i++) {
            int kind = ARMS.charAt(base + i) - '0';
            if (kind == 0) continue;
            float weight = kind == 2 ? 2 * pixel : pixel;
            for (int j = kind == 3 ? -1 : 0; j <= 1; j += 2) {
                float offset = j * pixel;
                float extra = kind == 3 ? pixel : 0;
                canvas.fillRect(switch (i) {
                    case 0 -> new Rect(l, my + offset, mx - l + weight + extra, weight);
                    case 1 -> new Rect(mx - extra, my + offset, r - mx + extra, weight);
                    case 2 -> new Rect(mx + offset, t, weight, my - t + weight + extra);
                    default -> new Rect(mx + offset, my - extra, weight, b - my + extra);
                }, ink);
            }
        }
    }

    /// Fills fractional, shaded and quadrant blocks, rounding each shared subdivision once.
    private static void block(Canvas canvas, Brush ink, int cp, float l, float t, float r, float b, float scale) {
        float w = r - l, h = b - t;
        float cx = snap(l + w / 2, scale), cy = snap(t + h / 2, scale);
        if (cp == 0x2580) canvas.fillRect(new Rect(l, t, w, cy - t), ink);
        else if (cp <= 0x2588) {
            float y = snap(b - h * (cp - 0x2580) / 8, scale);
            canvas.fillRect(new Rect(l, y, w, b - y), ink);
        } else if (cp <= 0x258F) {
            float x = snap(l + w * (0x2590 - cp) / 8, scale);
            canvas.fillRect(new Rect(l, t, x - l, h), ink);
        } else if (cp == 0x2590) canvas.fillRect(new Rect(cx, t, r - cx, h), ink);
        else if (cp <= 0x2593) {
            canvas.withOpacity((cp - 0x2590) * .25f, c -> c.fillRect(new Rect(l, t, w, h), ink));
        } else if (cp == 0x2594) canvas.fillRect(new Rect(l, t, w, snap(h / 8, scale)), ink);
        else if (cp == 0x2595) {
            float x = snap(r - w / 8, scale);
            canvas.fillRect(new Rect(x, t, r - x, h), ink);
        } else {
            int mask = Character.digit(QUADRANTS.charAt(cp - 0x2596), 16);
            if ((mask & 1) != 0) canvas.fillRect(new Rect(l, t, cx - l, cy - t), ink);
            if ((mask & 2) != 0) canvas.fillRect(new Rect(cx, t, r - cx, cy - t), ink);
            if ((mask & 4) != 0) canvas.fillRect(new Rect(l, cy, cx - l, b - cy), ink);
            if ((mask & 8) != 0) canvas.fillRect(new Rect(cx, cy, r - cx, b - cy), ink);
        }
    }
}
