package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

import java.util.Objects;

/// Fixed-pitch row geometry shared by both scroll axes. All distances are logical units.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FixedGridLayout {
    /// Fixed track count, or zero for adaptive sizing.
    private final int count;
    /// Exact or maximum track width, or zero for a fixed number of flexible tracks.
    private final float cross;
    /// Fixed main-axis dimension or width-to-height ratio.
    private final float main;
    /// Space between successive tracks.
    private final float crossGap;
    /// Space between successive rows.
    private final float mainGap;
    /// Whether cells keep their exact cross-axis size.
    private final boolean fixed;
    /// Whether the main dimension is a width-to-height ratio.
    private final boolean ratio;

    /// Requires positive dimensions and finite nonnegative spacing.
    private FixedGridLayout(int count, float cross, float main, float crossGap, float mainGap,
                            boolean fixed, boolean ratio) {
        if (count < 0 || !(main > 0) || !(cross >= 0) || !(crossGap >= 0) || !(mainGap >= 0)
                || !Float.isFinite(main + mainGap) || !Float.isFinite(cross + crossGap)
                || cross == 0 && (count == 0 || fixed)) throw new IllegalArgumentException("Invalid grid dimensions");
        this.count = count;
        this.cross = cross;
        this.main = main;
        this.crossGap = crossGap;
        this.mainGap = mainGap;
        this.fixed = fixed;
        this.ratio = ratio;
    }

    /// Divides available width evenly among a fixed number of tracks.
    public static FixedGridLayout fixedCount(int count, float mainExtent, float mainSpacing, float crossSpacing) {
        return new FixedGridLayout(count, 0, mainExtent, crossSpacing, mainSpacing, false, false);
    }

    /// Keeps a fixed width-to-height ratio for either orientation.
    public static FixedGridLayout fixedCountWithAspectRatio(int count, float aspectRatio,
                                                             float mainSpacing, float crossSpacing) {
        return new FixedGridLayout(count, 0, aspectRatio, crossSpacing, mainSpacing, false, true);
    }

    /// Uses the smallest number of equal tracks that satisfies the maximum width.
    public static FixedGridLayout maxCrossAxisExtent(float maximum, float mainExtent,
                                                     float mainSpacing, float crossSpacing) {
        return new FixedGridLayout(0, maximum, mainExtent, crossSpacing, mainSpacing, false, false);
    }

    /// Keeps exact cell dimensions, fitting whole tracks when the count is nonpositive.
    public static FixedGridLayout fixedCellSize(float crossExtent, float mainExtent, float crossSpacing,
                                               float mainSpacing, int count) {
        return new FixedGridLayout(Math.max(0, count), crossExtent, mainExtent, crossSpacing, mainSpacing, true, false);
    }

    /// Resolves a vertical grid at the supplied width.
    public Resolved resolve(float crossExtent) { return resolve(crossExtent, ScrollAxis.VERTICAL); }

    /// Resolves column count, dimensions and strides before slot selection.
    public Resolved resolve(float crossExtent, ScrollAxis axis) {
        Objects.requireNonNull(axis);
        if (!Float.isFinite(crossExtent) || crossExtent < 0) throw new IllegalArgumentException("Invalid grid width");
        int columns = count;
        if (columns == 0) {
            double stride = (double) cross + crossGap;
            columns = Math.max(1, fixed ? (int) (Math.floor((crossExtent - cross) / stride) + 1)
                    : (int) Math.ceil(((double) crossExtent + crossGap) / stride));
        }
        float width = fixed ? cross : Math.max(0, (crossExtent - (columns - 1) * crossGap) / columns);
        float height = !ratio ? main : axis == ScrollAxis.VERTICAL ? width / main : width * main;
        return new Resolved(columns, width, height, (double) width + crossGap, (double) height + mainGap);
    }

    /// Constant-time row queries for a resolved cross-axis size.
    @NotNullByDefault
    public record Resolved(int columns, float cellCrossExtent, float cellMainExtent,
                           double crossStride, double mainPitch) {
        /// Zero-sized flexible tracks are allowed when no space is available.
        public Resolved {
            if (columns <= 0 || !(cellCrossExtent >= 0 && cellCrossExtent <= crossStride)
                    || !(cellMainExtent >= 0 && cellMainExtent <= mainPitch)
                    || !Double.isFinite(crossStride) || !Double.isFinite(mainPitch)) {
                throw new IllegalArgumentException("Invalid resolved grid");
            }
        }

        /// Includes a partially populated trailing row.
        public int rowCount(int itemCount) { return Math.ceilDiv(itemCount, columns); }

        /// Document length excludes the trailing gap.
        public double totalMainExtent(int itemCount) {
            return itemCount == 0 ? 0 : (rowCount(itemCount) - 1) * mainPitch + cellMainExtent;
        }

        /// First row ending strictly beyond the coordinate, skipping spacing.
        public int firstRow(double coordinate) {
            return mainPitch == 0 ? 0 : Math.max(0, (int) (Math.floor((coordinate - cellMainExtent) / mainPitch) + 1));
        }

        /// Exclusive row limit for a half-open window.
        public int endRow(double coordinate, int itemCount) {
            return mainPitch == 0 ? 0 : Math.clamp((int) Math.ceil(coordinate / mainPitch), 0, rowCount(itemCount));
        }

        /// Logical row start of the indexed cell.
        public double mainOrigin(int index) { return (index / columns) * mainPitch; }

        /// Logical track start of the indexed cell.
        public double crossOrigin(int index) { return (index % columns) * crossStride; }

        /// Nearest or strictly directional absolute stop, accounting for clipped edge rows.
        public double findSnapStop(double localReference, int direction, double fraction, float viewportExtent,
                                   int itemCount, double start, double maxScroll) {
            double reference = start + localReference;
            if (itemCount == 0 || mainPitch == 0) return reference;
            double first = start + fraction * (cellMainExtent - (double) viewportExtent);
            double row = Math.floor((reference - first) / mainPitch);
            int last = rowCount(itemCount) - 1;
            double before = Math.clamp(first + Math.clamp(row, 0, last) * mainPitch, 0, maxScroll);
            double after = Math.clamp(first + Math.clamp(row + 1, 0, last) * mainPitch, 0, maxScroll);
            if (direction > 0) return after > reference ? after : reference;
            if (direction < 0) {
                if (before >= reference) before = Math.clamp(first + Math.clamp(row - 1, 0, last) * mainPitch, 0, maxScroll);
                return before < reference ? before : reference;
            }
            return Math.abs(reference - before) <= Math.abs(after - reference) ? before : after;
        }
    }
}
