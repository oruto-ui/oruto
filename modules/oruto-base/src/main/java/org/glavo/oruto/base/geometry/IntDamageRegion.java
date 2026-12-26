package org.glavo.oruto.base.geometry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.jetbrains.annotations.*;

/// Disjoint physical pixels. Only bounded accumulation may add pixels outside the exact union.
@NotNullByDefault
@SuppressWarnings("exports")
public final class IntDamageRegion {
    /// Default budget for conservative pending damage.
    public static final int DEFAULT_MAX_RECTS = 32;
    /// No physical pixels.
    public static final IntDamageRegion EMPTY = new IntDamageRegion(List.of());
    /// Nonempty disjoint rectangles.
    private final @Unmodifiable List<IntRect> rects;
    /// Outer extent.
    private final IntRect bounds;
    /// Pixel count excluding holes.
    private final long totalPixels;

    /// Freezes already disjoint coverage.
    private IntDamageRegion(List<IntRect> pieces) {
        rects = List.copyOf(pieces);
        var box = IntRect.EMPTY;
        long total = 0;
        for (var r : rects) {
            box = box.union(r);
            total += area(r);
        }
        bounds = box;
        totalPixels = total;
    }

    /// Wraps a physical rectangle.
    public static IntDamageRegion of(IntRect rect) {
        return rect.isEmpty() ? EMPTY : new IntDamageRegion(List.of(rect));
    }

    /// Forms an exact union of arbitrary rectangles.
    public static IntDamageRegion of(@Unmodifiable List<IntRect> rects) {
        var pieces = new ArrayList<IntRect>();
        for (var r : rects) include(pieces, r);
        return normalized(pieces);
    }

    /// Whether no pixels are covered.
    public boolean isEmpty() { return rects.isEmpty(); }

    /// Number of disjoint rectangles.
    public int size() { return rects.size(); }

    /// Frozen coverage.
    public @Unmodifiable List<IntRect> rects() { return rects; }

    /// Outer extent, empty at the origin for an empty region.
    public IntRect bounds() { return bounds; }

    /// Number of covered pixels.
    public long totalPixels() { return totalPixels; }

    /// Pixel count without integer overflow.
    private static long area(IntRect rect) { return (long) rect.width() * rect.height(); }

    /// Appends the four possible bands of a minus b.
    private static void subtractRect(IntRect a, IntRect b, List<IntRect> out) {
        var i = a.intersect(b);
        if (i.isEmpty()) {
            out.add(a);
            return;
        }
        if (a.y() < i.y()) out.add(new IntRect(a.x(), a.y(), a.width(), i.y() - a.y()));
        if (a.bottom() > i.bottom()) out.add(new IntRect(a.x(), i.bottom(), a.width(), a.bottom() - i.bottom()));
        if (a.x() < i.x()) out.add(new IntRect(a.x(), i.y(), i.x() - a.x(), i.height()));
        if (a.right() > i.right()) out.add(new IntRect(i.right(), i.y(), a.right() - i.right(), i.height()));
    }

    /// Removes one rectangle exactly.
    public IntDamageRegion subtract(IntRect mask) {
        if (!bounds.intersects(mask)) return this;
        if (mask.contains(bounds)) return EMPTY;
        var pieces = new ArrayList<IntRect>();
        for (var r : rects) subtractRect(r, mask, pieces);
        return normalized(pieces);
    }

    /// Removes every masked pixel without applying a complexity limit.
    public IntDamageRegion subtract(IntDamageRegion mask) {
        if (!bounds.intersects(mask.bounds)) return this;
        if (mask.size() == 1) return subtract(mask.rects.getFirst());
        var pieces = new ArrayList<>(rects);
        for (var cut : mask.rects) {
            remove(pieces, cut);
            if (pieces.isEmpty()) return EMPTY;
        }
        return normalized(pieces);
    }

    /// Splits only intersecting pieces, leaving new fragments for the next cut.
    private static void remove(ArrayList<IntRect> pieces, IntRect cut) {
        for (int i = pieces.size() - 1; i >= 0; i--) {
            if (pieces.get(i).intersects(cut)) subtractRect(pieces.remove(i), cut, pieces);
        }
    }

    /// Clips without approximating the result.
    public IntDamageRegion intersect(IntRect clip) {
        if (clip.contains(bounds)) return this;
        if (!clip.intersects(bounds)) return EMPTY;
        var pieces = new ArrayList<IntRect>();
        for (var r : rects) if (r.intersects(clip)) pieces.add(r.intersect(clip));
        return normalized(pieces);
    }

    /// Includes one rectangle exactly.
    public IntDamageRegion union(IntRect rect) {
        if (rect.isEmpty()) return this;
        if (rect.contains(bounds)) return of(rect);
        var pieces = new ArrayList<>(rects);
        include(pieces, rect);
        return normalized(pieces);
    }

    /// Includes another region exactly.
    public IntDamageRegion union(IntDamageRegion other) {
        if (isEmpty()) return other;
        if (other.isEmpty() || this == other) return this;
        var pieces = new ArrayList<>(rects);
        for (var r : other.rects) include(pieces, r);
        return normalized(pieces);
    }

    /// Adds only the uncovered portion of a rectangle.
    private static void include(ArrayList<IntRect> pieces, IntRect rect) {
        if (rect.isEmpty()) return;
        var extra = new ArrayList<IntRect>();
        extra.add(rect);
        for (var r : pieces) {
            if (r.intersects(rect)) remove(extra, r);
            if (extra.isEmpty()) return;
        }
        pieces.addAll(extra);
    }

    /// Accumulates pending synchronization with the default complexity budget.
    public IntDamageRegion unionBounded(IntDamageRegion other) {
        return unionBounded(other, DEFAULT_MAX_RECTS);
    }

    /// Conservatively limits pending damage. Never use this to describe completed writes.
    public IntDamageRegion unionBounded(IntDamageRegion other, int maxRects) {
        if (maxRects < 1) throw new IllegalArgumentException("Invalid damage limit");
        if (size() == 1 && bounds.contains(other.bounds)) return this;
        if (other.size() == 1 && other.bounds.contains(bounds)) return other;
        var pieces = new ArrayList<IntRect>();
        for (var region : List.of(this, other)) {
            for (var rect : region.rects) {
                include(pieces, rect);
                if (pieces.size() > maxRects) coalesce(pieces);
                while (pieces.size() > maxRects) mergeCheapest(pieces);
            }
        }
        return normalized(pieces);
    }

    /// Absorbs overlaps after joining the pair with least pixel waste, ensuring progress.
    private static void mergeCheapest(ArrayList<IntRect> pieces) {
        int first = 0, second = 1;
        long best = Long.MAX_VALUE;
        for (int i = 0; i < pieces.size(); i++) {
            var a = pieces.get(i);
            for (int j = i + 1; j < pieces.size(); j++) {
                var b = pieces.get(j);
                long cost = area(a.union(b)) - area(a) - area(b);
                if (cost < best) {
                    best = cost;
                    first = i;
                    second = j;
                }
            }
        }
        var box = pieces.remove(second).union(pieces.remove(first));
        for (int i = 0; i < pieces.size();) {
            if (box.intersects(pieces.get(i))) {
                box = box.union(pieces.remove(i));
                i = 0;
            } else i++;
        }
        pieces.add(box);
    }

    /// Maximum pair-search size before falling back to a bounded sliding window.
    private static final int FULL_SEARCH_LIMIT = 64;
    /// Number of following row-major neighbors scanned by the fragmentation guard.
    private static final int WINDOW_SIZE = 8;

    /// Coalesces disjoint rectangles using an extra gap-pixel budget per saved transfer and a soft region cap.
    public IntDamageRegion coalesceForTransfer(long mergeOverheadPixels, int maxRegions) {
        return coalesceForTransfer(mergeOverheadPixels, maxRegions, Integer.MAX_VALUE, Integer.MAX_VALUE, Long.MAX_VALUE);
    }

    /// Coalesces disjoint rectangles for transfer while enforcing hard per-rectangle dimension and area limits.
    public IntDamageRegion coalesceForTransfer(long mergeOverheadPixels, int maxRegions,
                                               int maxRectWidth, int maxRectHeight, long maxRectPixels) {
        if (mergeOverheadPixels < 0 || maxRegions < 1
                || maxRectWidth < 1 || maxRectHeight < 1 || maxRectPixels < 1) {
            throw new IllegalArgumentException("Invalid transfer coalescing limits");
        }
        if (rects.size() <= 1) return this;
        if (maxRegions == 1 && fits(bounds, maxRectWidth, maxRectHeight, maxRectPixels)) return of(bounds);

        var pieces = new ArrayList<>(rects);
        var absorbed = new boolean[pieces.size()];
        var eval = new MergeEval();

        if (pieces.size() > FULL_SEARCH_LIMIT) {
            boolean progress = true;
            while (progress && pieces.size() > 1) {
                progress = false;
                for (int i = 0; i < pieces.size(); i++) {
                    int bestJ = -1;
                    long bestScore = 0, bestWaste = Long.MAX_VALUE;
                    int end = Math.min(pieces.size(), i + WINDOW_SIZE + 1);
                    for (int j = i + 1; j < end; j++) {
                        evaluate(pieces, i, j, mergeOverheadPixels, absorbed, eval);
                        if (eval.score <= 0 && fits(eval.box, maxRectWidth, maxRectHeight, maxRectPixels)
                                && (bestJ < 0 || eval.score < bestScore
                                || (eval.score == bestScore && eval.waste < bestWaste))) {
                            bestJ = j;
                            bestScore = eval.score;
                            bestWaste = eval.waste;
                        }
                    }
                    if (bestJ >= 0) {
                        i = applyMerge(pieces, i, bestJ, absorbed);
                        progress = true;
                    }
                }
                if (progress) pieces.sort(Comparator.comparingInt(IntRect::y).thenComparingInt(IntRect::x));
            }
            if (pieces.size() > FULL_SEARCH_LIMIT) {
                if (pieces.size() > maxRegions) {
                    if (fits(bounds, maxRectWidth, maxRectHeight, maxRectPixels) && maxRegions < FULL_SEARCH_LIMIT) {
                        return of(bounds);
                    }
                    while (pieces.size() > maxRegions) {
                        int bestI = -1, bestJ = -1, bestCount = 0;
                        long bestWaste = Long.MAX_VALUE;
                        for (int i = 0; i < pieces.size(); i++) {
                            int end = Math.min(pieces.size(), i + WINDOW_SIZE + 1);
                            for (int j = i + 1; j < end; j++) {
                                evaluate(pieces, i, j, mergeOverheadPixels, absorbed, eval);
                                if (fits(eval.box, maxRectWidth, maxRectHeight, maxRectPixels)
                                        && (bestI < 0 || eval.waste < bestWaste
                                        || (eval.waste == bestWaste && eval.count > bestCount))) {
                                    bestI = i;
                                    bestJ = j;
                                    bestWaste = eval.waste;
                                    bestCount = eval.count;
                                }
                            }
                        }
                        if (bestI < 0) break;
                        applyMerge(pieces, bestI, bestJ, absorbed);
                        pieces.sort(Comparator.comparingInt(IntRect::y).thenComparingInt(IntRect::x));
                    }
                }
                return finalizeTransfer(pieces, maxRectWidth, maxRectHeight, maxRectPixels);
            }
        }

        // Phase A: greedily apply overhead-justified merges.
        while (mergeOverheadPixels > 0 && pieces.size() > 1) {
            int bestI = -1, bestJ = -1;
            long bestScore = 0, bestWaste = Long.MAX_VALUE;
            for (int i = 0; i < pieces.size(); i++) {
                for (int j = i + 1; j < pieces.size(); j++) {
                    evaluate(pieces, i, j, mergeOverheadPixels, absorbed, eval);
                    if (eval.score <= 0 && fits(eval.box, maxRectWidth, maxRectHeight, maxRectPixels)
                            && (bestI < 0 || eval.score < bestScore
                            || (eval.score == bestScore && eval.waste < bestWaste))) {
                        bestI = i;
                        bestJ = j;
                        bestScore = eval.score;
                        bestWaste = eval.waste;
                    }
                }
            }
            if (bestI < 0) break;
            applyMerge(pieces, bestI, bestJ, absorbed);
        }

        // Phase B: enforce the soft maxRegions cap with minimal added waste while respecting hard limits.
        while (pieces.size() > maxRegions) {
            int bestI = -1, bestJ = -1, bestCount = 0;
            long bestWaste = Long.MAX_VALUE;
            for (int i = 0; i < pieces.size(); i++) {
                for (int j = i + 1; j < pieces.size(); j++) {
                    evaluate(pieces, i, j, mergeOverheadPixels, absorbed, eval);
                    if (fits(eval.box, maxRectWidth, maxRectHeight, maxRectPixels)
                            && (bestI < 0 || eval.waste < bestWaste
                            || (eval.waste == bestWaste && eval.count > bestCount))) {
                        bestI = i;
                        bestJ = j;
                        bestWaste = eval.waste;
                        bestCount = eval.count;
                    }
                }
            }
            if (bestI < 0) break;
            applyMerge(pieces, bestI, bestJ, absorbed);
        }

        return finalizeTransfer(pieces, maxRectWidth, maxRectHeight, maxRectPixels);
    }

    /// Reusable result container for evaluating candidate merges without per-pair allocation.
    private static final class MergeEval {
        /// Bounding box after transitive overlap absorption.
        IntRect box = IntRect.EMPTY;
        /// Number of disjoint pieces absorbed.
        int count;
        /// Gap pixels introduced outside the absorbed pieces.
        long waste;
        /// Net gap-pixel score after subtracting saved transfer overhead.
        long score;
    }

    /// Whether a rectangle stays within the hard transfer limits.
    private static boolean fits(IntRect r, int maxW, int maxH, long maxPx) {
        return r.width() <= maxW && r.height() <= maxH && area(r) <= maxPx;
    }

    /// Evaluates joining pieces i and j with fixed-point absorption of any intersecting pieces.
    private static void evaluate(ArrayList<IntRect> pieces, int i, int j,
                                 long mergeOverheadPixels, boolean[] absorbed, MergeEval out) {
        int n = pieces.size();
        for (int m = 0; m < n; m++) absorbed[m] = false;
        var a = pieces.get(i);
        var b = pieces.get(j);
        absorbed[i] = true;
        absorbed[j] = true;
        var box = a.union(b);
        long covered = area(a) + area(b);
        int count = 2;
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int m = 0; m < n; m++) {
                if (absorbed[m]) continue;
                var c = pieces.get(m);
                if (box.intersects(c)) {
                    absorbed[m] = true;
                    box = box.union(c);
                    covered += area(c);
                    count++;
                    changed = true;
                }
            }
        }
        long waste = area(box) - covered;
        long saved = count - 1L;
        long credit = mergeOverheadPixels > Long.MAX_VALUE / saved ? Long.MAX_VALUE : saved * mergeOverheadPixels;
        out.box = box;
        out.count = count;
        out.waste = waste;
        out.score = waste - credit;
    }

    /// Removes all transitively absorbed pieces for (i, j) and inserts their union at the first absorbed slot.
    private static int applyMerge(ArrayList<IntRect> pieces, int i, int j, boolean[] absorbed) {
        int n = pieces.size();
        for (int m = 0; m < n; m++) absorbed[m] = false;
        var box = pieces.get(i).union(pieces.get(j));
        absorbed[i] = true;
        absorbed[j] = true;
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int m = 0; m < n; m++) {
                if (absorbed[m]) continue;
                var c = pieces.get(m);
                if (box.intersects(c)) {
                    absorbed[m] = true;
                    box = box.union(c);
                    changed = true;
                }
            }
        }
        int insertAt = i;
        for (int m = n - 1; m >= 0; m--) {
            if (absorbed[m]) {
                pieces.remove(m);
                insertAt = m;
            }
        }
        pieces.add(insertAt, box);
        return insertAt;
    }

    /// Joins exact edge-sharing neighbors only when the result fits within the hard transfer limits.
    private static IntDamageRegion finalizeTransfer(ArrayList<IntRect> pieces,
                                                    int maxW, int maxH, long maxPx) {
        if (pieces.isEmpty()) return EMPTY;
        for (int i = 0; i < pieces.size(); i++) {
            var a = pieces.get(i);
            for (int j = i + 1; j < pieces.size(); j++) {
                var b = pieces.get(j);
                if (a.x() == b.x() && a.width() == b.width() && (a.bottom() == b.y() || b.bottom() == a.y())
                        || a.y() == b.y() && a.height() == b.height() && (a.right() == b.x() || b.right() == a.x())) {
                    var union = a.union(b);
                    if (fits(union, maxW, maxH, maxPx)) {
                        pieces.set(i, union);
                        pieces.remove(j);
                        i = -1;
                        break;
                    }
                }
            }
        }
        pieces.sort(Comparator.comparingInt(IntRect::y).thenComparingInt(IntRect::x));
        return new IntDamageRegion(pieces);
    }

    /// Freezes exact bands in row-major order.
    private static IntDamageRegion normalized(ArrayList<IntRect> pieces) {
        if (pieces.isEmpty()) return EMPTY;
        coalesce(pieces);
        pieces.sort(Comparator.comparingInt(IntRect::y).thenComparingInt(IntRect::x));
        return new IntDamageRegion(pieces);
    }

    /// Joins only neighbors sharing an entire edge.
    private static void coalesce(ArrayList<IntRect> pieces) {
        for (int i = 0; i < pieces.size(); i++) {
            var a = pieces.get(i);
            for (int j = i + 1; j < pieces.size(); j++) {
                var b = pieces.get(j);
                if (a.x() == b.x() && a.width() == b.width() && (a.bottom() == b.y() || b.bottom() == a.y())
                        || a.y() == b.y() && a.height() == b.height() && (a.right() == b.x() || b.right() == a.x())) {
                    pieces.set(i, a.union(pieces.remove(j)));
                    i = -1;
                    break;
                }
            }
        }
    }

    /// Extracts maximal horizontal 32-pixel tile runs and extends identical runs vertically.
    public static IntDamageRegion fromTileBitmap(long @Unmodifiable [] dirtyBits, int pitch, int rows,
                                                  int width, int height) {
        if (pitch < 0 || rows < 0 || width < 0 || height < 0
                || Math.multiplyExact(pitch, rows) > dirtyBits.length * 64L)
            throw new IllegalArgumentException("Invalid tile grid");
        var pieces = new ArrayList<IntRect>();
        int cols = Math.min(pitch, Math.ceilDiv(width, 32));
        int[] previous = new int[cols];
        for (int y = 0; y < rows && y * 32L < height; y++) {
            int top = y * 32, h = Math.min(32, height - top);
            int row = y * pitch;
            for (int x = 0; x < cols;) {
                if (!bit(dirtyBits, row + x)) {
                    x++;
                    continue;
                }
                int start = x++;
                while (x < cols && bit(dirtyBits, row + x)) x++;
                int left = start * 32, w = (int) Math.min(width, x * 32L) - left;
                int last = previous[start] - 1;
                if (last >= 0) {
                    var old = pieces.get(last);
                    if (old.bottom() == top && old.width() == w) {
                        pieces.set(last, new IntRect(left, old.y(), w, old.height() + h));
                        continue;
                    }
                }
                pieces.add(new IntRect(left, top, w, h));
                previous[start] = pieces.size();
            }
        }
        return pieces.isEmpty() ? EMPTY : new IntDamageRegion(pieces);
    }

    /// Reads one row-major bit.
    private static boolean bit(long @Unmodifiable [] words, int index) {
        return (words[index >>> 6] & (1L << index)) != 0;
    }

    /// Compares the normalized bands.
    @Override public boolean equals(@Nullable Object other) {
        return other instanceof IntDamageRegion region && rects.equals(region.rects);
    }

    /// Hashes the stored bands.
    @Override public int hashCode() { return rects.hashCode(); }

    /// Lists physical bands.
    @Override public String toString() { return "IntDamageRegion" + rects; }
}
