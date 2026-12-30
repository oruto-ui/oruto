package org.glavo.oruto.base.geometry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.jetbrains.annotations.*;

/// Conservative logical repaint coverage with a bounded number of disjoint rectangles.
@NotNullByDefault
public final class DamageRegion {
    /// Default complexity budget per frame.
    public static final int DEFAULT_MAX_RECTS = 16;
    /// No changed pixels.
    public static final DamageRegion EMPTY = new DamageRegion(List.of(), Rect.EMPTY, 0);
    /// Frozen coverage in reading order.
    private final @Unmodifiable List<Rect> rects;
    /// Outer extent.
    private final Rect bounds;
    /// Sum of the disjoint areas.
    private final float totalArea;

    /// Stores normalized coverage.
    private DamageRegion(@Unmodifiable List<Rect> rects, Rect bounds, float totalArea) {
        this.rects = rects;
        this.bounds = bounds;
        this.totalArea = totalArea;
    }

    /// Wraps one nonempty rectangle.
    public static DamageRegion of(Rect rect) {
        return rect.isEmpty() ? EMPTY : new DamageRegion(List.of(rect), rect, (float) area(rect));
    }

    /// Normalizes a snapshot of the given rectangles.
    public static DamageRegion of(@Unmodifiable List<Rect> rects) {
        var builder = builder();
        rects.forEach(builder::add);
        return builder.build();
    }

    /// Creates a default accumulator.
    public static Builder builder() { return builder(DEFAULT_MAX_RECTS); }

    /// Creates an accumulator with a positive rectangle budget.
    public static Builder builder(int maxRects) { return new Builder(maxRects); }

    /// Whether nothing changed.
    public boolean isEmpty() { return rects.isEmpty(); }

    /// Number of disjoint rectangles.
    public int size() { return rects.size(); }

    /// Immutable coverage.
    public @Unmodifiable List<Rect> rects() { return rects; }

    /// Outer extent or the empty rectangle.
    public Rect bounds() { return bounds; }

    /// Logical area including any conservative joins.
    public float totalArea() { return totalArea; }

    /// Tests actual rectangles, excluding gaps.
    public boolean intersects(Rect area) {
        return bounds.intersects(area) && overlaps(rects, area);
    }

    /// Includes another rectangle.
    public DamageRegion union(Rect rect) {
        if (rect.isEmpty()) return this;
        var builder = builder();
        rects.forEach(builder::add);
        return builder.add(rect).build();
    }

    /// Includes another region.
    public DamageRegion union(DamageRegion other) {
        if (other.isEmpty()) return this;
        if (isEmpty()) return other;
        var builder = builder();
        rects.forEach(builder::add);
        other.rects.forEach(builder::add);
        return builder.build();
    }

    /// Clips coverage to a viewport.
    public DamageRegion intersect(Rect clip) {
        if (!bounds.intersects(clip)) return EMPTY;
        if (contains(clip, bounds)) return this;
        var builder = builder(Math.max(1, size()));
        for (var rect : rects) builder.add(rect.intersect(clip));
        return builder.build();
    }

    /// Tests closed edge containment.
    private static boolean contains(Rect outer, Rect inner) {
        return outer.x() <= inner.x() && outer.y() <= inner.y()
                && outer.maxX() >= inner.maxX() && outer.maxY() >= inner.maxY();
    }

    /// Tests positive-area intersection with a member.
    private static boolean overlaps(List<Rect> rects, Rect area) {
        for (var rect : rects) if (rect.intersects(area)) return true;
        return false;
    }

    /// Uses double precision for merge costs.
    private static double area(Rect r) { return (double) r.width() * r.height(); }

    /// Accumulates changes until a frame is ready for publication.
    @NotNullByDefault
    public static final class Builder {
        /// Maximum retained count.
        private final int limit;
        /// Disjoint candidates.
        private final ArrayList<Rect> rects = new ArrayList<>();

        /// Requires a positive budget.
        private Builder(int limit) {
            if (limit < 1) throw new IllegalArgumentException("Invalid damage limit");
            this.limit = limit;
        }

        /// Tests a sample window against changes accumulated so far.
        public boolean intersects(Rect area) { return overlaps(rects, area); }

        /// Whether the accumulator has no damage.
        public boolean isEmpty() { return rects.isEmpty(); }

        /// Joins overlaps and inexpensive touching pairs, splits strongly sparse intersections
        /// (such as crossed hairline rules) to avoid bounding-box explosion, then enforces the budget.
        public Builder add(Rect r) {
            if (r.isEmpty()) return this;
            addInternal(r, 0);
            return this;
        }

        /// Adds {@code r} with bounded residual splitting for sparse crossings so coverage stays disjoint.
        private void addInternal(Rect r, int depth) {
            if (r.isEmpty()) return;
            for (int i = 0; i < rects.size();) {
                var e = rects.get(i);
                if (contains(e, r)) return;
                if (contains(r, e)) {
                    rects.remove(i);
                    continue;
                }
                if (r.x() <= e.maxX() && e.x() <= r.maxX() && r.y() <= e.maxY() && e.y() <= r.maxY()) {
                    double unionArea = area(e.union(r));
                    double sumArea = area(e) + area(r);
                    float ox = Math.min(r.maxX(), e.maxX()) - Math.max(r.x(), e.x());
                    float oy = Math.min(r.maxY(), e.maxY()) - Math.max(r.y(), e.y());
                    // Ignore sub-milli-pixel float rounding slivers from previous residual splits.
                    if (ox > 1e-3f && oy > 1e-3f) {
                        // Split sparse crossings (e.g. crosshair lines) into disjoint strips when budget allows.
                        if (depth < 4 && unionArea > sumArea * 2.0 && rects.size() + 3 <= limit) {
                            splitAndAdd(r, e, depth + 1);
                            return;
                        }
                        r = r.union(rects.remove(i));
                        i = 0;
                        continue;
                    }
                    // Skip edge-touch merging for residual strips so they cannot weld back across the obstacle.
                    if ((depth == 0 || depth == Integer.MAX_VALUE) && unionArea <= sumArea * 1.1) {
                        r = r.union(rects.remove(i));
                        i = 0;
                        continue;
                    }
                }
                i++;
            }
            rects.add(r);
            if (rects.size() > limit) mergeCheapest();
        }

        /// Subtracts {@code obstacle} from {@code piece} into at most four disjoint non-empty strips.
        private void splitAndAdd(Rect piece, Rect obstacle, int nextDepth) {
            float top = Math.max(piece.y(), obstacle.y());
            float bottom = Math.min(piece.maxY(), obstacle.maxY());
            if (piece.y() < obstacle.y()) {
                addInternal(new Rect(piece.x(), piece.y(), piece.width(), obstacle.y() - piece.y()), nextDepth);
            }
            if (piece.maxY() > obstacle.maxY()) {
                addInternal(new Rect(piece.x(), obstacle.maxY(), piece.width(), piece.maxY() - obstacle.maxY()), nextDepth);
            }
            if (bottom > top) {
                if (piece.x() < obstacle.x()) {
                    addInternal(new Rect(piece.x(), top, obstacle.x() - piece.x(), bottom - top), nextDepth);
                }
                if (piece.maxX() > obstacle.maxX()) {
                    addInternal(new Rect(obstacle.maxX(), top, piece.maxX() - obstacle.maxX(), bottom - top), nextDepth);
                }
            }
        }

        /// Rechecks overlaps introduced by the least expensive conservative join.
        private void mergeCheapest() {
            int first = 0, second = 1;
            double best = Double.POSITIVE_INFINITY;
            for (int i = 0; i < rects.size(); i++) {
                var a = rects.get(i);
                for (int j = i + 1; j < rects.size(); j++) {
                    var b = rects.get(j);
                    double cost = area(a.union(b)) - area(a) - area(b);
                    if (cost < best) {
                        best = cost;
                        first = i;
                        second = j;
                    }
                }
            }
            // Never re-split during budget compaction so rect count strictly decreases.
            addInternal(rects.remove(second).union(rects.remove(first)), Integer.MAX_VALUE);
        }

        /// Freezes the region and combines dense coverage into one rectangle.
        public DamageRegion build() {
            if (rects.isEmpty()) return EMPTY;
            if (rects.size() == 1) return of(rects.getFirst());
            Rect box = Rect.EMPTY;
            double total = 0;
            for (var r : rects) {
                box = box.union(r);
                total += area(r);
            }
            if (total >= 0.8 * area(box)) return of(box);
            rects.sort(Comparator.comparingDouble(Rect::y).thenComparingDouble(Rect::x));
            return new DamageRegion(List.copyOf(rects), box, (float) total);
        }
    }

    /// Compares normalized rectangles.
    @Override public boolean equals(@Nullable Object other) {
        return other instanceof DamageRegion region && rects.equals(region.rects);
    }

    /// Hashes normalized rectangles.
    @Override public int hashCode() { return rects.hashCode(); }

    /// Lists repaint rectangles.
    @Override public String toString() { return "DamageRegion" + rects; }
}
