package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Arrays;
import static org.glavo.oruto.font.internal.hint.FixedMath.*;
import static org.glavo.oruto.font.internal.hint.HintFailure.*;

/// One twilight or glyph point set. Only the glyph zone includes phantom points.
@NotNullByDefault
final class Zone {
    /// Curve membership and independent interpolation anchors.
    static final int ON = 1, X = 2, Y = 4;
    /// Design, scaled original and current coordinates.
    int[] ux = {}, uy = {}, ox = {}, oy = {}, x = {}, y = {};
    /// Point attributes.
    byte[] flags = {};
    /// Inclusive contour end indices.
    int[] ends = {};
    /// Logical lengths including any phantoms.
    int count, contours;

    /// Reserves an exact logical range and reuses previous capacity.
    void resize(int n, int paths) {
        count = n;
        contours = paths;
        if (x.length < n) {
            int size = Math.max(n, x.length * 2);
            ux = new int[size];
            uy = new int[size];
            ox = new int[size];
            oy = new int[size];
            x = new int[size];
            y = new int[size];
            flags = new byte[size];
        }
        if (ends.length < paths) ends = new int[Math.max(paths, ends.length * 2)];
    }

    /// Clears the virtual points for a fresh execution.
    void clear(int n) {
        resize(n, 0);
        Arrays.fill(x, 0, n, 0);
        Arrays.fill(y, 0, n, 0);
        Arrays.fill(ox, 0, n, 0);
        Arrays.fill(oy, 0, n, 0);
        Arrays.fill(flags, 0, n, (byte) 0);
    }

    /// Checks a point before any coordinate or flag access.
    int point(int i) { return checked(i, count); }

    /// Initializes one glyph point.
    void set(int i, int a, int b, int scaledX, int scaledY, int flag) {
        ux[i] = a;
        uy[i] = b;
        ox[i] = x[i] = scaledX;
        oy[i] = y[i] = scaledY;
        flags[i] = (byte) (flag & ON);
    }

    /// Applies a projected movement along the freedom vector.
    void move(GraphicsState g, int i, int distance) {
        int mx = g.movement(g.fx), my = g.movement(g.fy);
        if ((mx | my) != 0) shift(g, i, mulFix(distance, mx), mulFix(distance, my), true);
    }

    /// Applies a displacement and optionally marks the affected axes as touched.
    void shift(GraphicsState g, int i, int dx, int dy, boolean touch) {
        if (g.fx != 0) {
            if (!g.compat()) x[i] += dx;
            if (touch) flags[i] |= X;
        }
        if (g.fy != 0) {
            if (!g.locked()) y[i] += dy;
            if (touch) flags[i] |= Y;
        }
    }

    /// Interpolates circular spans between consecutive touched points, including the closing span.
    void interpolate(boolean horizontal) {
        int[] design = horizontal ? ux : uy, original = horizontal ? ox : oy, current = horizontal ? x : y;
        int mask = horizontal ? X : Y;
        int first = 0;
        for (int c = 0; c < contours; c++) {
            int last = ends[c], anchor = first;
            while (anchor <= last && (flags[anchor] & mask) == 0) anchor++;
            if (anchor <= last) {
                int left = anchor;
                do {
                    int right = left;
                    do right = right == last ? first : right + 1;
                    while ((flags[right] & mask) == 0);
                    int a = left, b = right;
                    if (design[a] > design[b]) {
                        a = right;
                        b = left;
                    }
                    int scale = divFix(current[b] - current[a], design[b] - design[a]);
                    for (int i = left == last ? first : left + 1; i != right; i = i == last ? first : i + 1) {
                        if (original[i] <= original[a]) current[i] = original[i] + current[a] - original[a];
                        else if (original[i] >= original[b]) current[i] = original[i] + current[b] - original[b];
                        else current[i] = current[a] + mulFix(design[i] - design[a], scale);
                    }
                    left = right;
                } while (left != anchor);
            }
            first = last + 1;
        }
    }
}
