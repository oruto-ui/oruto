package org.glavo.oruto.font.internal.hint;

import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Places smooth CFF stems without rounding their thickness. All coordinates are baseline-relative.
@NotNullByDefault
final class CffStemGrid {
    /// Minimum room left for a counter when moving a stem to a pixel boundary.
    private static final double GAP = .5;
    /// Previously used stem positions survive changes of hint mask within one glyph.
    private final double[] placed, placedTop;
    /// Active stems in ascending order of design height.
    private final int[] ids;
    /// First and last design ordinate for each stem, equal for a ghost.
    private final double[] low, high;
    /// Corresponding device ordinates and possible second-pass adjustment.
    private final double[] from, to, retry;
    /// Anchors and previously fitted stems cannot move again.
    private final boolean[] fixed;
    /// Number of stems in the current map.
    private int count;

    /// Reserves the bounded Type 2 stem workspace.
    CffStemGrid(int capacity) {
        placed = new double[capacity];
        placedTop = new double[capacity];
        ids = new int[capacity];
        low = new double[capacity];
        high = new double[capacity];
        from = new double[capacity];
        to = new double[capacity];
        retry = new double[capacity];
        fixed = new boolean[capacity];
    }

    /// Clears placements from the previous glyph.
    void reset() {
        Arrays.fill(placed, Double.NaN);
    }

    /// Starts a new set of active stems.
    void clear() {
        count = 0;
    }

    /// Returns a reusable lower edge, or NaN on the first activation.
    double position(int id) {
        return placed[id];
    }

    /// Returns the exact upper edge after a previous placement.
    double topPosition(int id) {
        return placedTop[id];
    }

    /// Inserts a non-overlapping stem. A locked stem has priority over later candidates.
    void add(int id, double bottom, double top, double y, double height, boolean anchor) {
        int index = count;
        while (index > 0 && low[ids[index - 1]] > bottom) index--;
        if (index > 0) {
            int prev = ids[index - 1];
            if (high[prev] >= bottom || to[prev] > y) return;
        }
        if (index < count) {
            int next = ids[index];
            if (top >= low[next] || y + height > from[next]) return;
            System.arraycopy(ids, index, ids, index + 1, count - index);
        }
        ids[index] = id;
        count++;
        low[id] = bottom;
        high[id] = top;
        from[id] = y;
        to[id] = y + height;
        fixed[id] = anchor;
    }

    /// Moves one stem to the closer available pixel boundary without changing its thickness.
    private void alignStem(int i, int id) {
        double a = from[id], b = to[id];
        double down = Math.min(a - Math.floor(a), b - Math.floor(b));
        double up = Math.min(Math.ceil(a) - a, Math.ceil(b) - b);
        boolean below = i == 0 || a - down >= to[ids[i - 1]] + GAP;
        boolean above = i + 1 == count || b + up <= from[ids[i + 1]] - GAP;
        double move = above && (!below || up <= down) ? up : below ? -down : 0;
        from[id] += move;
        to[id] += move;
        retry[id] = !above && (!below || up < down) ? up - move : 0;
    }

    /// Records the original edge spacing before retrying constrained upward moves.
    void align(double @Nullable [] firstPass) {
        int n = 0;
        for (int i = 0; i < count; i++) {
            int id = ids[i];
            if (!fixed[id]) alignStem(i, id);
            if (firstPass != null) {
                firstPass[n++] = from[id];
                if (high[id] > low[id]) firstPass[n++] = to[id];
            }
        }
        // A higher stem may have freed space that was unavailable on the first pass.
        for (int i = count - 1; i >= 0; i--) {
            int id = ids[i];
            if (!fixed[id] && retry[id] > 0 && i + 1 < count && to[id] + retry[id] <= from[ids[i + 1]] - GAP) {
                from[id] += retry[id];
                to[id] += retry[id];
            }
            placed[id] = from[id];
            placedTop[id] = to[id];
        }
    }

    /// Exports the ordered control points of the vertical interpolation map.
    int write(double[] source, double[] fitted) {
        int n = 0;
        for (int i = 0; i < count; i++) {
            int id = ids[i];
            source[n] = low[id];
            fitted[n++] = from[id];
            if (high[id] > low[id]) {
                source[n] = high[id];
                fitted[n++] = to[id];
            }
        }
        return n;
    }
}
