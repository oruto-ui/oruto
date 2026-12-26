package org.glavo.oruto.scene.strips;

import org.glavo.oruto.scene.FillRule;
import org.jetbrains.annotations.NotNullByDefault;

/// Resolves fill changes along y-monotone chains before integrating the covered area.
@NotNullByDefault
final class WindingSweep {
    /// Start events sorted by nonnegative device y.
    private long[] starts = new long[64];
    /// Live chains in increasing x order.
    private int[] active = new int[64];
    /// Current edge, step in input order and signed fill boundary direction per chain.
    private int[] edge = new int[64], step = new int[64], direction = new int[64];
    /// Horizontal position at the current event and change in x per unit y of each edge.
    private double[] x = new double[64], slope = new double[64];
    /// Limits of the unprocessed interval and the chain's horizontal bounds.
    private double[] begin = new double[64], end = new double[64], left = new double[64], right = new double[64];
    /// Next intersection for each pair of neighboring chains.
    private int[] neighbor = new int[64];
    /// Ordinate at which the cached order must be reconsidered.
    private double[] until = new double[64];

    /// Collects consecutive edges that can be followed in one vertical direction.
    private int chains(LineBuffer lines) {
        if (starts.length < lines.size) {
            int n = lines.x0.length;
            starts = new long[n];
            active = new int[n];
            edge = new int[n];
            step = new int[n];
            direction = new int[n];
            x = new double[n];
            slope = new double[n];
            begin = new double[n];
            end = new double[n];
            left = new double[n];
            right = new double[n];
            neighbor = new int[n];
            until = new double[n];
        }
        int count = 0;
        for (int i = 0; i < lines.size;) {
            int first = i;
            float y = lines.y0[i];
            if (y == lines.y1[i]) {
                i++;
                continue;
            }
            boolean down = y < lines.y1[i];
            float l = lines.x0[i], r = l;
            do {
                slope[i] = ((double) lines.x1[i] - lines.x0[i]) / ((double) lines.y1[i] - lines.y0[i]);
                l = Math.min(l, lines.x1[i]);
                r = Math.max(r, lines.x1[i]);
                i++;
            } while (i < lines.size && lines.x0[i] == lines.x1[i - 1] && lines.y0[i] == lines.y1[i - 1]
                    && (down ? lines.y0[i] < lines.y1[i] : lines.y0[i] > lines.y1[i]));
            float low = Math.max(lines.top, down ? y : lines.y1[i - 1]);
            starts[count] = ((long) Float.floatToIntBits(low == 0 ? 0 : low) << 32) | count;
            edge[count] = down ? first : i - 1;
            step[count] = down ? 1 : -1;
            end[count] = Math.min(lines.bottom, down ? lines.y1[i - 1] : y);
            left[count] = l;
            right[count] = r;
            direction[count] = 0;
            neighbor[count++] = -1;
        }
        return count;
    }

    /// Subdivides only at a change of vertical direction or an actual crossing.
    void emit(LineBuffer lines, FillRule rule, TileBinner bins, KeySort order) {
        int count = chains(lines);
        order.sort(starts, count);
        int cursor = 0, size = 0;
        double y = 0;
        while (cursor < count || size > 0) {
            int kept = 0;
            for (int j = 0; j < size; j++) {
                int i = active[j];
                if (end[i] > y) active[kept++] = i;
                else advance(lines, bins, i, end[i], true);
            }
            size = kept;
            if (size == 0) {
                if (cursor == count) break;
                y = start(cursor);
            }
            while (cursor < count && start(cursor) <= y) active[size++] = (int) starts[cursor++];
            double next = cursor < count ? start(cursor) : Double.POSITIVE_INFINITY;
            for (int j = 0; j < size; j++) {
                int i = active[j];
                next = Math.min(next, end[i]);
                advance(lines, bins, i, y, false);
                x[i] = position(lines, edge[i], y);
                int k = j;
                while (k > 0 && after(active[k - 1], i)) {
                    active[k] = active[k - 1];
                    k--;
                }
                active[k] = i;
            }
            int winding = 0;
            boolean inside = false;
            for (int j = 0; j < size; j++) {
                int i = active[j];
                if (j > 0) {
                    int a = active[j - 1];
                    if (neighbor[a] != i || until[a] <= y) {
                        neighbor[a] = i;
                        until[a] = crossing(lines, a, i, y);
                    }
                    next = Math.min(next, until[a]);
                }
                winding += step[i];
                boolean filled = rule == FillRule.NON_ZERO ? winding != 0 : (winding & 1) != 0;
                int dir = inside == filled ? 0 : filled ? 1 : -1;
                if (dir != direction[i]) {
                    advance(lines, bins, i, y, true);
                    begin[i] = y;
                    direction[i] = dir;
                }
                inside = filled;
            }
            y = next;
        }
    }

    /// Returns a start ordinate from the event prefix.
    private double start(int cursor) {
        return Float.intBitsToFloat((int) (starts[cursor] >>> 32));
    }

    /// Evaluates a chain edge at an event.
    private double position(LineBuffer lines, int i, double y) {
        return lines.x0[i] + (y - lines.y0[i]) * slope[i];
    }

    /// Breaks ties at shared vertices and intersections by the outgoing slope.
    private boolean after(int a, int b) {
        double delta = x[a] - x[b];
        if (Math.abs(delta) <= 1e-10 * Math.max(1, Math.max(Math.abs(x[a]), Math.abs(x[b]))))
            return slope[edge[a]] > slope[edge[b]];
        return delta > 0;
    }

    /// Finds the earliest exchange of order between adjacent chains.
    private double crossing(LineBuffer lines, int a, int b, double y) {
        double stop = Math.min(end[a], end[b]);
        if (right[a] < left[b]) return stop;
        int u = edge[a], v = edge[b];
        double top = y;
        while (top < stop) {
            double yu = Math.max(lines.y0[u], lines.y1[u]), yv = Math.max(lines.y0[v], lines.y1[v]);
            double bottom = Math.min(yu, yv);
            if (slope[u] > slope[v]) {
                double distance = position(lines, v, top) - position(lines, u, top);
                double event = top + Math.max(0, distance) / (slope[u] - slope[v]);
                if (event > y && event < bottom) return event;
            }
            if (yu == bottom) u += step[a];
            if (yv == bottom) v += step[b];
            top = bottom;
        }
        return stop;
    }

    /// Emits completed edges and optionally closes the current fill interval.
    private void advance(LineBuffer lines, TileBinner bins, int i, double y, boolean close) {
        int k = edge[i];
        while (true) {
            double bottom = Math.max(lines.y0[k], lines.y1[k]);
            if (bottom > y && !close) break;
            double to = Math.min(bottom, y);
            if (direction[i] != 0 && to > begin[i]) bins.segment(lines, k, slope[k], begin[i], to, direction[i]);
            begin[i] = to;
            if (bottom > y || bottom == end[i]) break;
            k += step[i];
        }
        edge[i] = k;
    }
}
