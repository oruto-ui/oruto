package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

import static java.lang.Math.abs;

/// Reusable TrueType light fitter. Segment selection, stem placement and interpolation
/// follow FreeType's autofit conventions in design units and 26.6 device coordinates.
@NotNullByDefault
final class LightHinter {
    /// Bounds the quadratic search for facing runs in a single dimension.
    private static final int LIMIT = 1000;
    /// Contour adjacency and outgoing near-axis direction (vertical +/-1, horizontal +/-2).
    private int[] next = new int[0], prev = new int[0], direction = new int[0];
    /// Adjacent significant vertices after collapsing very short vectors.
    private int[] before = new int[0], after = new int[0];
    /// Weak vertices interpolate along contours, strong ones between edges.
    private boolean[] weak = new boolean[0], touched = new boolean[0];
    /// Fitted abscissae held until both design-space passes finish.
    private float[] fittedX = new float[0];
    /// Unscaled and scaled coordinates for the active axis.
    private int[] u = new int[0], original = new int[0];
    /// Pooled line segments and sorted edges.
    private final @Nullable Segment[] segments = new Segment[LIMIT];
    /// Edge slots reordered by design coordinate on each dimension.
    private final @Nullable Edge[] edges = new Edge[LIMIT];
    /// Active counts, major direction and fixed-point device scale.
    private int count, edgeCount, major, scale;
    /// Largest reference width for the alphabetic pairing penalty.
    int widest;
    /// Per-glyph accent positioning rules.
    private final AccentFitter accents = new AccentFitter();
    /// Maximum distance for an isolated point to join an existing edge.
    private int clusterDistance;
    /// Orientation of the outermost contours.
    private boolean clockwise;
    /// Whether the script fits horizontal strokes from the top down.
    private boolean descending;

    /// A maximal near-axis run and its best facing run.
    @NotNullByDefault
    private static final class Segment {
        /// Inclusive vertex interval and traversal direction.
        int first, last, dir;
        /// Midpoint on the fitted axis and extent on the other axis.
        int pos, low, high, deviation;
        /// Pairing cost, overlap and cluster index.
        int score, length, edge;
        /// Linked stem side and optional serif base, or -1.
        int link, serif;
        /// Whether the run ends in a short curved extremum.
        boolean round;

        /// Prefers a longer overlap when two stem widths are comparable.
        void consider(int other, int width, int overlap) {
            if (8 * width < 9 * score && (8 * width < 7 * score || overlap > length)) {
                link = other;
                score = width;
                length = overlap;
            }
        }
    }

    /// Cluster of collinear segments sharing a displacement.
    @NotNullByDefault
    private static final class Edge {
        /// Representative design coordinate, direction and device coordinates.
        int pos, dir, initial, fit;
        /// Indices of the paired edge and serif base, or -1.
        int link, serif;
        /// Orthogonal span of the first and last runs for serif collision checks.
        int firstLow, firstHigh, lastLow, lastHigh;
        /// Balance of rounded and straight segments.
        int curves;
        /// Whether an alignment zone or stem has positioned this edge.
        boolean done, blue, neutral;

        /// Follows another edge without changing the scaled width.
        void follow(Edge base) {
            fit = initial + base.fit - base.initial;
            done = true;
        }
    }

    /// Multiplies by a 16.16 factor, rounding half away from zero.
    static int mul(int a, int factor) {
        long v = (long) a * factor;
        return (int) ((v + (v < 0 ? 32767 : 32768)) >> 16);
    }

    /// Rounds a signed product divided by a positive denominator.
    private static int ratio(int x, int y, int denominator) {
        if (denominator < 0) return -ratio(x, y, -denominator);
        long v = (long) x * y;
        return (int) ((v + (v < 0 ? -denominator / 2 : denominator / 2)) / denominator);
    }

    /// Classifies near-axis vectors and weak control points in the original design.
    private void prepare(GlyphOutlineScratch s, int em) {
        if (s.points > next.length) {
            int n = s.xs.length;
            fittedX = new float[n];
            next = new int[n];
            prev = new int[n];
            direction = new int[n];
            before = new int[n];
            after = new int[n];
            weak = new boolean[n];
            touched = new boolean[n];
            u = new int[n];
            original = new int[n];
        }
        int near = 20 * em / 2048;
        long area = 0;
        for (int c = 0, start = 0; c < s.contours; c++) {
            int end = s.endPts[c];
            for (int i = start; i <= end; i++) {
                int j = next[i] = i == end ? start : i + 1;
                prev[j] = i;
                area += (long) s.xs[i] * (int) s.ys[j] - (long) s.ys[i] * (int) s.xs[j];
                direction[i] = 0;
                weak[i] = false;
                before[i] = after[i] = i;
            }
            int first = start;
            while (distance(s, first, prev[first]) < 2 * near - 1 && prev[first] != start) first = prev[first];
            int base = first, j = first;
            do {
                j = next[j];
                if (distance(s, j, base) < near) {
                    weak[j] = true;
                    continue;
                }
                int dx = (int) (s.xs[j] - s.xs[base]), dy = (int) (s.ys[j] - s.ys[base]);
                int dir = abs(dy) > 14 * abs(dx) ? Integer.signum(dy)
                        : abs(dx) > 14 * abs(dy) ? 2 * Integer.signum(dx) : 0;
                after[base] = j;
                before[j] = base;
                for (int k = base; k != j; k = next[k]) direction[k] = dir;
                base = j;
            } while (j != first);
            after[base] = first;
            before[first] = base;
            start = end + 1;
        }
        clockwise = area <= 0;
        for (int i = 0; i < s.points; i++) {
            if (weak[i] || direction[i] != 0 || direction[prev[i]] != 0) continue;
            int a = before[i], b = after[i];
            if (((int) (s.xs[i] - s.xs[a]) ^ (int) (s.xs[b] - s.xs[i])) >= 0
                    && ((int) (s.ys[i] - s.ys[a]) ^ (int) (s.ys[b] - s.ys[i])) >= 0) {
                weak[i] = true;
                before[b] = a;
                after[a] = b;
            }
        }
        for (int i = 0; i < s.points; i++) {
            if (weak[i] || (s.flags[i] & 1) == 0) weak[i] = true;
            else if (direction[i] != 0) weak[i] = abs(direction[prev[i]]) == abs(direction[i]);
            else if (direction[prev[i]] == 0) {
                int a = before[i], b = after[i], span = length(s, a, b);
                if (length(s, a, i) + length(s, i, b) - span < (span >> 4)) {
                    weak[i] = true;
                    before[b] = a;
                    after[a] = b;
                }
            }
        }
    }

    /// Approximate Euclidean length for the flat-corner test.
    private static int length(GlyphOutlineScratch s, int a, int b) {
        int x = (int) abs(s.xs[a] - s.xs[b]), y = (int) abs(s.ys[a] - s.ys[b]);
        return Math.max(x, y) + ((3 * Math.min(x, y)) >> 3);
    }

    /// Manhattan length in design units.
    private static int distance(GlyphOutlineScratch s, int a, int b) {
        return (int) (abs(s.xs[a] - s.xs[b]) + abs(s.ys[a] - s.ys[b]));
    }

    /// Extracts runs cyclically, including runs that straddle the contour start.
    private boolean analyze(GlyphOutlineScratch s, int em, boolean x, boolean alphabetic) {
        major = (clockwise ? 1 : -1) * (x ? 1 : -2);
        float[] values = x ? s.xs : s.ys;
        float[] lengths = x ? s.ys : s.xs;
        for (int i = 0; i < s.points; i++) u[i] = Math.round(values[i]);
        count = 0;
        for (int c = 0, start = 0; c < s.contours; c++) {
            int end = s.endPts[c], first = start;
            if (alphabetic && accents.ordinate(first) != Integer.MIN_VALUE) {
                start = end + 1;
                continue;
            }
            if (abs(direction[first]) == abs(major)) {
                // A contour entirely parallel to this axis starts at its original point.
                while (abs(direction[prev[first]]) == abs(major)) {
                    first = prev[first];
                    if (first == start) break;
                }
            }
            start = end + 1;
            int i = first, initial = count;
            int runMin = 0, runMax = 0;
            do {
                int dir = direction[i];
                if (abs(dir) != abs(major) && (alphabetic || next[i] != i)) {
                    i = next[i];
                    continue;
                }
                int from = i;
                do i = next[i]; while (i != first && direction[i] == dir);
                boolean reversal = count > initial && segments[count - 1].last == from;
                if (reversal) count--;
                if (count == LIMIT) return false;
                var seg = segments[count];
                if (seg == null) segments[count] = seg = new Segment();
                count++;
                int min = u[from], max = min, low = from, high = from;
                int minOn = 32000, maxOn = -32000;
                for (int k = from; ; k = next[k]) {
                    min = Math.min(min, u[k]);
                    max = Math.max(max, u[k]);
                    if (lengths[k] < lengths[low]) low = k;
                    if (lengths[k] > lengths[high]) high = k;
                    if ((s.flags[k] & 1) != 0) {
                        minOn = Math.min(minOn, (int) lengths[k]);
                        maxOn = Math.max(maxOn, (int) lengths[k]);
                    }
                    if (k == i) break;
                }
                // At a reversal both runs determine the edge coordinate, but only the longer
                // run supplies the direction, stem overlap and curvature. A tie favors the new run.
                runMin = reversal ? Math.min(runMin, min) : min;
                runMax = reversal ? Math.max(runMax, max) : max;
                seg.pos = (runMin + runMax) >> 1;
                seg.deviation = (runMax - runMin) >> 1;
                seg.last = i;
                if (reversal && seg.high - seg.low > lengths[high] - lengths[low]) continue;
                seg.first = from;
                seg.dir = dir;
                seg.score = 32000;
                seg.length = 0;
                seg.serif = seg.link = -1;
                seg.low = (int) lengths[low];
                seg.high = (int) lengths[high];
                seg.round = (s.flags[low] & s.flags[high] & 1) == 0 && maxOn - minOn < em / 14;
            } while (i != first);
        }
        return true;
    }

    /// Measures the narrowest group of mutually facing stems in a reference glyph.
    int standardWidth(GlyphOutlineScratch s, int em, boolean x) {
        prepare(s, em);
        int fallback = 50 * em / 2048;
        if (!analyze(s, em, x, false)) return fallback;
        pair(em, true, 0);
        int n = 0;
        int[] widths = new int[count];
        for (int i = 0; i < count; i++) {
            var a = segments[i];
            if (a.link > i && segments[a.link].link == i) widths[n++] = abs(segments[a.link].pos - a.pos);
        }
        if (n == 0) return fallback;
        Arrays.sort(widths, 0, n);
        widest = widths[n - 1];
        int sum = widths[0], end = 1;
        while (end < n && widths[end] - widths[0] <= em / 100) sum += widths[end++];
        if (end == n) widest = sum / end;
        return sum / end;
    }

    /// Finds opposite runs that overlap along the stem.
    private void pair(int em, boolean alphabetic, int reference) {
        int min = Math.max(1, 8 * em / 2048);
        for (int i = 0; i < count; i++) {
            var a = segments[i];
            if (a.dir != major) continue;
            for (int j = 0; j < count; j++) {
                var b = segments[j];
                if (b.dir != -major || b.pos < a.pos) continue;
                int overlap = Math.min(a.high, b.high) - Math.max(a.low, b.low);
                if (overlap < min) continue;
                int width = b.pos - a.pos;
                if (alphabetic) {
                    if (width == 0) continue;
                    int cost = width;
                    if (reference > 0) {
                        int delta = Math.max(0, (width << 10) / reference - 1024);
                        cost = delta > 10000 ? 32000 : delta * delta / 3000;
                    }
                    cost += (6000 * em / 2048) / overlap;
                    if (cost < a.score) {
                        a.score = cost;
                        a.link = j;
                    }
                    if (cost < b.score) {
                        b.score = cost;
                        b.link = i;
                    }
                } else {
                    a.consider(j, width, overlap);
                    b.consider(i, width, overlap);
                }
            }
        }
    }

    /// Resolves nested stems narrower than three pixels before clustering the edges.
    private void resolve() {
        int limit = ratio(192, 65536, scale);
        for (int i = 0; i < count; i++) {
            var a = segments[i];
            if (a.link < 0 || a.score >= limit) continue;
            var b = segments[a.link];
            if (b.link != i || b.pos <= a.pos) continue;
            for (int j = 0; j < count; j++) {
                var outer = segments[j];
                if (outer.pos > a.pos || outer.link < 0 || outer.score <= a.score || outer.score >= 4 * a.score) continue;
                int partner = outer.link;
                if (segments[partner].link != j || segments[partner].pos < b.pos) continue;
                if (a.length < outer.length * 3) {
                    a.link = b.link = -1;
                    break;
                }
                for (int k = 0; k < count; k++) {
                    var seg = segments[k];
                    if (seg.link == j || seg.link == partner) {
                        seg.serif = seg.link == j ? a.link : i;
                        seg.link = -1;
                    }
                }
            }
        }
        for (int i = 0; i < count; i++) {
            var a = segments[i];
            if (a.link < 0) continue;
            var b = segments[a.link];
            if (b.link == i) continue;
            a.link = -1;
            if (b.score < limit || a.score < 4 * b.score) a.serif = b.link;
        }
    }

    /// Groups near-collinear runs only if the opposite sides are also compatible.
    private void cluster(int width, boolean alphabetic) {
        int threshold = width / 5;
        if (alphabetic) threshold = ratio(Math.min(16, mul(threshold, scale)), 65536, scale);
        else if (mul(threshold, scale) > 16) threshold = ratio(16, 65536, scale);
        clusterDistance = threshold;
        edgeCount = 0;
        for (int i = 0; i < count; i++) {
            var a = segments[i];
            a.edge = -1;
            if (alphabetic && a.deviation > ratio(32, 65536, scale)) continue;
            int found = -1, best = threshold;
            search:
            for (int j = 0; j < edgeCount; j++) {
                var e = edges[j];
                int d = abs(a.pos - e.pos);
                if (e.dir != a.dir || d >= best) continue;
                if (alphabetic) {
                    found = j;
                    break;
                }
                if (a.link >= 0) {
                    for (int k = 0; k < i; k++) {
                        var b = segments[k];
                        if (b.edge == j && b.link >= 0 &&
                                abs(segments[b.link].pos - segments[a.link].pos) >= threshold) continue search;
                    }
                }
                found = j;
                best = d;
            }
            if (found < 0) {
                var e = edges[edgeCount];
                if (e == null) e = new Edge();
                found = edgeCount++;
                while (found > 0) {
                    var left = edges[found - 1];
                    if ((descending ? left.pos > a.pos : left.pos < a.pos) || left.pos == a.pos && a.dir == major) break;
                    edges[found--] = left;
                }
                for (int k = 0; k < i; k++) if (segments[k].edge >= found) segments[k].edge++;
                edges[found] = e;
                e.pos = a.pos;
                e.dir = a.dir;
                e.initial = e.fit = mul(a.pos, scale);
                e.firstLow = a.low;
                e.firstHigh = a.high;
                e.curves = 0;
                e.link = e.serif = -1;
                e.neutral = e.blue = e.done = false;
            }
            a.edge = found;
            edges[found].lastLow = a.low;
            edges[found].lastHigh = a.high;
            edges[found].curves += a.round ? 1 : -1;
        }
        for (int i = 0; i < count; i++) {
            var a = segments[i];
            if (a.edge < 0) continue;
            var e = edges[a.edge];
            boolean serif = a.serif >= 0 && segments[a.serif].edge != a.edge;
            int other = serif ? a.serif : a.link;
            if (other < 0) continue;
            var b = segments[other];
            if (b.edge < 0) continue;
            int old = serif ? e.serif : e.link;
            if (old >= 0 && abs(a.pos - b.pos) >= abs(e.pos - edges[old].pos)) continue;
            if (serif) e.serif = b.edge;
            else e.link = b.edge;
        }
    }

    /// Fits the closest active boundary and carries the facing edge with it.
    private boolean zones(CJKMetrics metrics, int em) {
        int limit = Math.min(32, mul(em / 40, scale));
        boolean anchored = false;
        for (int i = 0; i < edgeCount; i++) {
            var e = edges[i];
            var zone = e.dir == major ? metrics.bottom() : metrics.top();
            if (zone == null || abs(mul(zone.fill() - zone.flat(), scale)) > 48) continue;
            int d = abs(e.pos - zone.fill()), f = abs(e.pos - zone.flat());
            if (mul(Math.min(d, f), scale) >= limit) continue;
            e.fit = (mul(zone.fill(), scale) + 32) & ~63;
            if (f < d) {
                int delta = mul(ratio(e.fit, 65536, scale) - zone.flat(), scale);
                e.fit -= Integer.signum(delta) * ((abs(delta) + 32) & ~63);
            }
            e.blue = anchored = true;
        }
        if (anchored) {
            for (int i = 0; i < edgeCount; i++) {
                var e = edges[i];
                if (e.done) continue;
                if (e.blue) {
                    e.done = true;
                    if (e.link >= 0 && !edges[e.link].blue) edges[e.link].follow(e);
                } else if (e.link >= 0 && edges[e.link].blue) {
                    var b = edges[e.link];
                    b.done = true;
                    e.follow(b);
                }
            }
        }
        return anchored;
    }

    /// Chooses the smallest displacement that avoids a faint sliver across a pixel boundary.
    private static int displacement(int low, int width, int gap) {
        int a = low & 63, b = (low + width) & 63;
        if (a == 0 || b == 0) return 0;
        if (width <= 64 - gap) return b >= width ? 0 : 64 - a <= b ? 64 - a : -b;
        if (Math.min(Math.min(a, b), 64 - Math.max(a, b)) <= gap) return 0;
        int tail = width & 63;
        if (tail < 32 && (64 - a <= tail || b <= tail)) return 0;
        int first = a <= 32 ? gap - a : 64 - gap - a;
        int second = b <= 32 ? gap - b : 64 - gap - b;
        return abs(first) <= abs(second) ? first : second;
    }

    /// Keeps intervening stems apart and preserves their original device widths.
    private void position(boolean x, boolean anchored) {
        int bias = 0, last = Integer.MIN_VALUE;
        for (int i = 0; i < edgeCount; i++) {
            var e = edges[i];
            if (e.done || e.link < 0) continue;
            var b = edges[e.link];
            if (Math.min(e.fit, b.fit) < last + 64) continue;
            if (e.link < i) {
                e.follow(b);
                last = e.fit;
                continue;
            }
            int width = b.initial - e.initial;
            int low = (e.initial + b.initial) / 2 + bias - width / 2;
            int gap = (x ? 5 : 3) * (e.curves >= 0 && b.curves >= 0 ? 3 : 1);
            int shift = Math.clamp(displacement(low, width, gap), -14, 14);
            if (x && !anchored) bias = shift;
            e.fit = low + shift;
            b.fit = last = e.fit + width;
            anchored = e.done = b.done = true;
        }
        if (x && (edgeCount == 6 || edgeCount == 12)) symmetry();
        for (int i = 0; i < edgeCount; i++) {
            var e = edges[i];
            if (!e.done && e.link < 0 && e.serif >= 0) e.follow(edges[e.serif]);
        }
        int left = -1, right = 0;
        for (int i = 0; i < edgeCount; i++) {
            var e = edges[i];
            if (e.done) {
                left = i;
                continue;
            }
            right = Math.max(right, i + 1);
            while (right < edgeCount && !edges[right].done) right++;
            if (left >= 0 && right < edgeCount) {
                var a = edges[left];
                var b = edges[right];
                e.fit = a.pos == b.pos ? a.fit : a.fit + ratio(e.pos - a.pos, b.fit - a.fit, b.pos - a.pos);
            } else if (left >= 0 || right < edgeCount) {
                var base = edges[left >= 0 ? left : right];
                e.fit = e.initial + base.fit - base.initial;
            }
        }
    }

    /// Maintains equal spacing for three repeated vertical stems.
    private void symmetry() {
        int step = edgeCount / 3, first = step / 2 - 1, third = first + 2 * step;
        var a = edges[first];
        var b = edges[first + step];
        var c = edges[third];
        if (a.link != first + 1 || b.link != first + step + 1 || c.link != third + 1
                || abs(a.initial + c.initial - 2 * b.initial) >= 8) return;
        int delta = 2 * b.fit - a.fit - c.fit;
        for (int i = 2 * step; i < edgeCount; i++) edges[i].fit += delta;
        c.done = edges[c.link].done = true;
    }

    /// Fits both dimensions while retaining the untouched design for the second pass.
    boolean fit(GlyphOutlineScratch s, LightMetrics profile, int em, float size, int cp) {
        scale = (int) Math.round(size * (64.0 * 65536) / em);
        if (scale <= 0) return false;
        prepare(s, em);
        descending = profile instanceof LatinMetrics latin && latin.descending();
        if (profile instanceof CJKMetrics metrics) {
            if (!analyze(s, em, true, false)) return false;
            axis(s, metrics, em, true, fittedX);
            if (!analyze(s, em, false, false)) return false;
            axis(s, metrics, em, false, s.ys);
        } else if (!latin(s, (LatinMetrics) profile, em, cp)) return false;
        System.arraycopy(fittedX, 0, s.xs, 0, s.points);
        return true;
    }

    /// Applies edge displacements, then interpolates the remaining original vertices.
    private void axis(GlyphOutlineScratch s, CJKMetrics metrics, int em, boolean x, float[] output) {
        pair(em, false, 0);
        resolve();
        cluster(x ? metrics.xWidth() : metrics.yWidth(), false);
        position(x, !x && zones(metrics, em));
        align(s, output, false);
    }

    /// Positions horizontal strokes while leaving horizontal coordinates at their scaled values.
    private boolean latin(GlyphOutlineScratch s, LatinMetrics metrics, int em, int cp) {
        for (int i = 0; i < s.points; i++) fittedX[i] = mul(Math.round(s.xs[i]), scale);
        if (metrics.zones().length == 0) {
            for (int i = 0; i < s.points; i++) s.ys[i] = mul(Math.round(s.ys[i]), scale);
            return true;
        }
        int scaled = mul(metrics.xHeight(), scale);
        if (scaled > 0) {
            int adjusted = ratio(scale, (scaled + 40) & ~63, scaled);
            if (adjusted > 0 && abs(mul(metrics.extent(), adjusted - scale)) < 128) scale = adjusted;
        }
        accents.prepare(abs(cp), metrics, scale, em);
        accents.wave(s, scale, prev, next);
        if (!analyze(s, em, false, true)) return false;
        pair(em, true, metrics.widest());
        for (int i = 0; i < count; i++) {
            var a = segments[i];
            if (a.link >= 0 && segments[a.link].link != i) {
                a.serif = segments[a.link].link;
                a.link = -1;
            }
        }
        cluster(metrics.width(), true);
        if (!AccentFitter.mark(cp)) latinZones(metrics, em);
        latinStems();
        align(s, s.ys, true);
        accents.separate(s, fittedX);
        return true;
    }

    /// Matches straight edges to reference heights and curved edges to their overshoots.
    private void latinZones(LatinMetrics metrics, int em) {
        for (int i = 0; i < edgeCount; i++) {
            var e = edges[i];
            if (accents.excludes(e.initial)) continue;
            int best = Math.min(32, mul(em / 40, scale));
            for (var zone : metrics.zones()) {
                if (!zone.neutral() && zone.top() == (e.dir == major)) continue;
                int overshoot = mul(zone.round() - zone.flat(), scale);
                if (abs(overshoot) > 48) continue;
                int target = (mul(zone.flat(), scale) + 32) & ~63;
                int distance = mul(abs(e.pos - zone.flat()), scale);
                if (distance < best) {
                    best = distance;
                    e.fit = target;
                    e.blue = true;
                    e.neutral = zone.neutral();
                }
                if (e.curves >= 0 && distance != 0 && !zone.neutral() && zone.top() == (e.pos > zone.flat())) {
                    distance = mul(abs(e.pos - zone.round()), scale);
                    if (distance < best) {
                        best = distance;
                        e.fit = target + Integer.signum(overshoot) * (abs(overshoot) < 32 ? 0 : abs(overshoot) < 48 ? 32 : 64);
                        e.blue = true;
                        e.neutral = false;
                    }
                }
            }
        }
    }

    /// Keeps a serif in place when an intervening stroke blocks its path to the stem.
    private boolean obstructed(int first, int last) {
        var a = edges[first];
        var b = edges[last];
        int low = Math.min(Math.min(a.firstLow, a.lastLow), Math.min(b.firstLow, b.lastLow));
        int high = Math.max(Math.max(a.firstHigh, a.lastHigh), Math.max(b.firstHigh, b.lastHigh));
        for (int i = first + 1; i < last; i++) {
            var e = edges[i];
            if (Math.min(e.firstLow, e.lastLow) <= high && Math.max(e.firstHigh, e.lastHigh) >= low) return true;
        }
        return false;
    }

    /// Anchors stems to active zones and rounds the nearest side of each wider stroke.
    private void latinStems() {
        int anchor = -1;
        for (int i = 0; i < edgeCount; i++) {
            var e = edges[i];
            if (e.done) continue;
            if (e.link >= 0) {
                var b = edges[e.link];
                if (e.blue && b.blue) {
                    if (b.neutral) b.blue = false;
                    else if (e.neutral) e.blue = false;
                }
                if (e.blue && !b.blue) b.follow(e);
                if (!e.blue && b.blue) {
                    b.done = true;
                    e.follow(b);
                }
            }
            if (e.blue) e.done = true;
            if (e.done && anchor < 0) anchor = i;
        }
        for (int i = 0; i < edgeCount; i++) {
            var e = edges[i];
            if (e.done || e.link < 0) continue;
            var b = edges[e.link];
            int width = b.initial - e.initial;
            int low = e.initial + (anchor < 0 ? 0 : edges[anchor].fit - edges[anchor].initial);
            if (b.done) {
                e.follow(b);
            } else if (width < 96) {
                int center = low + (width >> 1);
                int first = ((center + 32) & ~63) - (width <= 64 ? 32 : 38);
                int middle = center - first < 32 ? first : first + 64;
                e.fit = middle - width / 2;
                b.fit = anchor < 0 ? e.fit + width : middle + width / 2;
            } else {
                int first = (low + 32) & ~63;
                int second = ((low + width + 32) & ~63) - width;
                e.fit = anchor < 0 || abs(first - low) < abs(second - low) ? first : second;
                b.fit = e.fit + width;
            }
            e.done = true;
            if (anchor < 0) {
                // Revisit the other side of the first stem in edge order to prevent crossings.
                anchor = i;
                continue;
            }
            b.done = true;
            if (i > 0 && (descending ? e.fit > edges[i - 1].fit : e.fit < edges[i - 1].fit)
                    && abs(b.fit - edges[i - 1].fit) > 16) e.fit = edges[i - 1].fit;
        }
        for (int i = 0; i < edgeCount; i++) {
            var e = edges[i];
            if (e.done) continue;
            int distance = e.serif < 0 || e.link >= 0 ? Integer.MAX_VALUE : abs(e.initial - edges[e.serif].initial);
            // FreeType searches only forward from the lower edge.
            if (!descending && distance < 96 && obstructed(Math.min(i, e.serif), Math.max(i, e.serif))) continue;
            if (distance < 80) {
                e.follow(edges[e.serif]);
            } else if (anchor < 0) {
                anchor = i;
                e.fit = (e.initial + 32) & ~63;
            } else {
                int j = i + 1;
                while (j < edgeCount && !edges[j].done) j++;
                int k = i - 1;
                while (k >= 0 && !edges[k].done) k--;
                if (k >= 0 && j < edgeCount) {
                    var a = edges[k];
                    var b = edges[j];
                    e.fit = a.initial == b.initial ? a.fit
                            : a.fit + ratio(e.initial - a.initial, b.fit - a.fit, b.initial - a.initial);
                } else {
                    var base = edges[anchor];
                    e.fit = base.fit + ((e.initial - base.initial + 16) & ~31);
                }
            }
            e.done = true;
        }
    }

    /// Interpolates the original contour between anchored segments.
    private void align(GlyphOutlineScratch s, float[] output, boolean snap) {
        Arrays.fill(touched, 0, s.points, false);
        for (int i = 0; i < s.points; i++) {
            output[i] = original[i] = mul(u[i], scale);
            if (snap && accents.ordinate(i) != Integer.MIN_VALUE) {
                output[i] = accents.ordinate(i);
                touched[i] = (s.flags[i] & 1) != 0;
            }
        }
        for (int i = 0; i < count; i++) {
            var seg = segments[i];
            if (seg.edge < 0) continue;
            var e = edges[seg.edge];
            for (int j = seg.first; ; j = next[j]) {
                output[j] = snap ? e.fit : output[j] + e.fit - e.initial;
                touched[j] = true;
                if (j == seg.last) break;
            }
        }
        if (edgeCount == 0) return;
        if (snap) {
            for (int i = 0; i < s.points; i++) {
                if (next[i] != i) continue;
                for (int j = 0; j < edgeCount; j++) {
                    if (abs(u[i] - edges[j].pos) < clusterDistance) {
                        output[i] = edges[j].fit;
                        touched[i] = true;
                        break;
                    }
                }
            }
        }
        for (int i = 0; i < s.points; i++) {
            if (touched[i] || weak[i]) continue;
            output[i] = strong(u[i], original[i]);
            touched[i] = true;
        }
        for (int c = 0, start = 0; c < s.contours; c++) {
            int end = s.endPts[c], first = start;
            start = end + 1;
            while (first <= end && !touched[first]) first++;
            if (first > end) continue;
            int a = first;
            do {
                int b = next[a];
                while (!touched[b]) b = next[b];
                if (b != next[a]) interpolate(a, b, output);
                a = b;
            } while (a != first);
        }
    }

    /// Maps an isolated corner by the surrounding fitted design edges.
    private int strong(int value, int scaled) {
        var first = edges[0];
        var last = edges[edgeCount - 1];
        if (value <= first.pos) return scaled + first.fit - first.initial;
        if (value >= last.pos) return scaled + last.fit - last.initial;
        int low = 0, high = edgeCount;
        while (low < high) {
            int mid = edgeCount <= 8 ? low : (low + high) >>> 1;
            var e = edges[mid];
            if (e.pos == value) return e.fit;
            if (e.pos < value) low = mid + 1;
            else high = mid;
        }
        var a = edges[low - 1];
        var b = edges[low];
        return a.fit + mul(value - a.pos, ratio(b.fit - a.fit, 65536, b.pos - a.pos));
    }

    /// Interpolates weak points cyclically in the original device space.
    private void interpolate(int from, int to, float[] output) {
        int a = original[from] <= original[to] ? from : to;
        int b = a == from ? to : from;
        int span = original[b] - original[a];
        int slope = span == 0 ? 0 : ratio((int) (output[b] - output[a]), 65536, span);
        for (int i = next[from]; i != to; i = next[i]) {
            int v = original[i];
            if (v <= original[a]) output[i] = output[a] + (v - original[a]);
            else if (v >= original[b]) output[i] = output[b] + (v - original[b]);
            else output[i] = output[a] + mul(v - original[a], slope);
        }
    }
}
