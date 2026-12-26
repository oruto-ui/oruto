package org.glavo.oruto.text;

import org.jetbrains.annotations.*;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.GlyphOutlineScratch;
import org.glavo.oruto.font.GlyphOutlineSink;
import java.util.Arrays;
import java.util.List;

/// Clips descender outlines against a horizontal decoration band in screen pixels.
@NotNullByDefault
final class UnderlineInk implements GlyphOutlineSink {
    /// Reusable decoder workspace.
    private final GlyphOutlineScratch scratch = new GlyphOutlineScratch();
    /// Sorted merged exclusion spans.
    private float[] ranges = new float[16];
    /// Used coordinate count.
    private int used;
    /// Local band and exclusion padding.
    private float low, high, gap;
    /// Current contour endpoints.
    private float x, y, startX, startY;
    /// Current glyph origin and shear.
    private float origin, shear;
    /// Ordered winding transitions at the band center.
    private float[] crossings = new float[16];
    /// Signed winding changes parallel to the crossing positions.
    private int[] directions = new int[16];
    /// Number of crossings in the current glyph.
    private int count;

    /// Emits the visible parts of one underline.
    void split(List<DecorationSegment> out, DecorationSegment mark, FontFace face, float size,
               int[] ids, float[] xs, float[] ys, float skew, boolean bold) {
        if (!face.hasTrueTypeOutlines() && !face.hasCffOutlines()) { out.add(mark); return; }
        used = 0;
        shear = skew;
        gap = Math.max(.6f, mark.thickness() * .7f) + (bold ? size * .035f : 0);
        float radius = mark.thickness() * (mark.style() == TextDecorationStyle.WAVY ? 2 : .5f) + .25f;
        float scale = face.unitsPerEm() / size;
        for (int i = 0; i < ids.length; i++) {
            low = mark.y() - ys[i] - radius;
            low = Math.max(.01f, low);
            high = mark.y() - ys[i] + radius;
            if (low >= high || !face.mayIntersectBand(ids[i], -high * scale, -low * scale)) continue;
            origin = xs[i];
            count = 0;
            face.emitOutline(ids[i], size, true, this, scratch);
            // Edges cover all partial intersections. A center scan fills solid interiors.
            int winding = 0;
            for (int j = 0; j < count; j++) {
                if (winding != 0) exclude(crossings[j - 1], crossings[j]);
                winding += directions[j];
            }
        }
        if (used == 0) { out.add(mark); return; }
        float cursor = mark.x(), end = cursor + mark.width();
        for (int i = 0; i < used && cursor < end; i += 2) {
            emit(out, mark, cursor, Math.min(end, ranges[i]));
            cursor = Math.max(cursor, ranges[i + 1]);
        }
        emit(out, mark, cursor, end);
    }

    /// Keeps the style and metric center of the original stroke.
    private static void emit(List<DecorationSegment> out, DecorationSegment m, float x, float end) {
        if (end > x) out.add(new DecorationSegment(m.line(), m.style(), x, m.y(), end - x, m.thickness(), m.color()));
    }

    @Override public void moveTo(float px, float py) {
        x = startX = px - shear * py;
        y = startY = py;
    }

    @Override public void lineTo(float px, float py) { line(px - shear * py, py); }

    /// Clips a linear section exactly at both edges of the band.
    private void line(float px, float py) {
        if (Math.min(y, py) <= high && Math.max(y, py) >= low) {
            float a = x, b = px;
            if (py != y) {
                float slope = (px - x) / (py - y);
                a += slope * (Math.clamp(y, low, high) - y);
                b += slope * (Math.clamp(py, low, high) - py);
            }
            exclude(Math.min(a, b), Math.max(a, b));
            float middle = (low + high) / 2;
            if ((y < middle) != (py < middle)) {
                float cx = x + (px - x) * ((middle - y) / (py - y));
                if (count == crossings.length) {
                    crossings = Arrays.copyOf(crossings, count * 2);
                    directions = Arrays.copyOf(directions, count * 2);
                }
                int i = count++;
                while (i > 0 && crossings[i - 1] > cx) {
                    crossings[i] = crossings[i - 1];
                    directions[i] = directions[i - 1];
                    i--;
                }
                crossings[i] = cx;
                directions[i] = py < y ? -1 : 1;
            }
        }
        x = px;
        y = py;
    }

    @Override public void quadTo(float cx, float cy, float px, float py) {
        cx -= shear * cy;
        px -= shear * py;
        curve((x + 2 * cx) / 3, (y + 2 * cy) / 3, (px + 2 * cx) / 3, (py + 2 * cy) / 3, px, py, 0);
    }

    @Override public void cubicTo(float ax, float ay, float bx, float by, float px, float py) {
        curve(ax - shear * ay, ay, bx - shear * by, by, px - shear * py, py, 0);
    }

    /// Rejects disjoint control hulls before bounded de Casteljau subdivision.
    private void curve(float a, float b, float c, float d, float u, float v, int depth) {
        if (Math.max(Math.max(y, b), Math.max(d, v)) < low || Math.min(Math.min(y, b), Math.min(d, v)) > high) {
            x = u;
            y = v;
            return;
        }
        if (depth == 10 || Math.abs(3*a - 2*x - u) + Math.abs(3*b - 2*y - v)
                + Math.abs(3*c - x - 2*u) + Math.abs(3*d - y - 2*v) < .05f) {
            line(u, v);
            return;
        }
        float l = (x+a)/2, m = (y+b)/2, r = (c+u)/2, s = (d+v)/2;
        float e = (l+(a+c)/2)/2, f = (m+(b+d)/2)/2, g = (r+(a+c)/2)/2, h = (s+(b+d)/2)/2;
        curve(l, m, e, f, (e+g)/2, (f+h)/2, depth+1);
        curve(g, h, r, s, u, v, depth+1);
    }

    @Override public void closePath() {
        line(startX, startY);
    }

    /// Inserts one clipped ink interval, keeping separate stems disjoint.
    private void exclude(float left, float right) {
        float a = origin + left - gap, b = origin + right + gap;
        int i = used;
        while (i > 0 && ranges[i - 1] >= a) i -= 2;
        int j = i;
        while (j < used && ranges[j] <= b) {
            a = Math.min(a, ranges[j]);
            b = Math.max(b, ranges[j + 1]);
            j += 2;
        }
        if (used == ranges.length) ranges = Arrays.copyOf(ranges, used * 2);
        System.arraycopy(ranges, j, ranges, i + 2, used - j);
        used += i + 2 - j;
        ranges[i] = a;
        ranges[i + 1] = b;
    }
}
