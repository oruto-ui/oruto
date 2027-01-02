package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SoftwareRegionConstraints;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/// Splits disjoint tile runs without exceeding the transfer budget or violating alignment constraints.
@NotNullByDefault
final class RegionPartitioner {
    /// No instances.
    private RegionPartitioner() {}

    /// Clips an optional axis limit to the last usable alignment step.
    private static int limit(int extent, int maximum, int alignment) {
        if (maximum == 0) return extent;
        int step = alignStep(alignment);
        int capped = Math.min(extent, maximum);
        return capped == extent ? extent : Math.max(step, capped / step * step);
    }

    /// Uses 32-pixel tile steps whenever compatible with {@code alignment}, otherwise {@code alignment} itself.
    private static int alignStep(int alignment) {
        return 32 % alignment == 0 ? 32 : alignment;
    }

    /// Maximum pixel count that fits in {@code maxRegionBytes} under {@code layout}.
    private static int maxPixels(SoftwareRegionConstraints constraints) {
        long bits = (long) constraints.maxRegionBytes() * 8L;
        return (int) Math.min(Integer.MAX_VALUE, bits / constraints.pixelLayout().bitsPerPixel());
    }

    /// Whether a rectangle fits strictly within hard dimension and packed byte limits.
    private static boolean fits(IntRect rect, int maxW, int maxH, int maxBytes, SoftwarePixelLayout layout) {
        return rect.width() <= maxW
                && rect.height() <= maxH
                && (long) layout.packedRowBytes(rect.width()) * rect.height() <= maxBytes;
    }

    /// Whether full rows can be transferred without a column split.
    static boolean bands(int width, SoftwareRegionConstraints constraints) {
        return constraints.fullWidthBandsOnly()
                && limit(width, constraints.maxRegionWidth(), constraints.alignX()) == width
                && 32L * constraints.pixelLayout().packedRowBytes(width) <= constraints.maxRegionBytes();
    }

    /// Whether region selection may include pixels outside the initial dirty bitmap.
    static boolean expandsDamage(int width, SoftwareRegionConstraints constraints) {
        return bands(width, constraints)
                || constraints.mergeOverheadPixels() > 0
                || constraints.maxRegions() > 0
                || constraints.alignX() > 1
                || constraints.alignY() > 1
                || constraints.minRegionWidth() > 0
                || constraints.minRegionHeight() > 0;
    }

    /// Expands {@code rect} outward to multiples of {@code alignX}/{@code alignY} and satisfies
    /// {@code minRegionWidth}/{@code minRegionHeight} by expanding inward when clamped at frame edges.
    static IntRect roundOut(IntRect rect, int frameWidth, int frameHeight, SoftwareRegionConstraints c) {
        if (rect.isEmpty() || frameWidth <= 0 || frameHeight <= 0) return IntRect.EMPTY;
        int ax = c.alignX();
        int ay = c.alignY();
        int minW = Math.min(c.minRegionWidth(), frameWidth);
        int minH = Math.min(c.minRegionHeight(), frameHeight);

        int x = Math.max(0, (rect.x() / ax) * ax);
        int y = Math.max(0, (rect.y() / ay) * ay);
        int right = (int) Math.min(frameWidth, Math.ceilDiv((long) rect.right(), ax) * ax);
        int bottom = (int) Math.min(frameHeight, Math.ceilDiv((long) rect.bottom(), ay) * ay);

        if (right - x < minW) {
            int needed = minW - (right - x);
            right = (int) Math.min(frameWidth, Math.ceilDiv((long) (right + needed), ax) * ax);
            if (right - x < minW) {
                int targetX = Math.max(0, x - (minW - (right - x)));
                x = (targetX / ax) * ax;
            }
        }
        if (bottom - y < minH) {
            int needed = minH - (bottom - y);
            bottom = (int) Math.min(frameHeight, Math.ceilDiv((long) (bottom + needed), ay) * ay);
            if (bottom - y < minH) {
                int targetY = Math.max(0, y - (minH - (bottom - y)));
                y = (targetY / ay) * ay;
            }
        }
        return new IntRect(x, y, right - x, bottom - y);
    }

    /// Reuses the exact damage computed for the frame. Null denotes all tiles.
    static @Unmodifiable List<IntRect> partition(TileBins bins, int width, int height,
                                                SoftwareRegionConstraints constraints, @Nullable IntDamageRegion damage) {
        if (bins.dirtyCount == 0) return List.of();
        var layout = constraints.pixelLayout();
        int maxBytes = constraints.maxRegionBytes();
        int pixels = maxPixels(constraints);
        int maxW = limit(width, constraints.maxRegionWidth(), constraints.alignX());
        int maxH = limit(height, constraints.maxRegionHeight(), constraints.alignY());
        var result = new ArrayList<IntRect>();
        if (bands(width, constraints)) {
            int rowBytes = layout.packedRowBytes(width);
            int maxRowsByBudget = (int) Math.max(1L, maxBytes / (32L * rowBytes));
            int rows = Math.max(1, Math.min(Math.ceilDiv(maxH, 32), maxRowsByBudget));
            for (int y = bins.top; y < bins.bottom; y += rows) {
                int end = Math.min(bins.bottom, y + rows);
                for (int i = y * bins.pitch; i < end * bins.pitch; i++) {
                    if (bins.isDirty(i)) {
                        int top = y * 32;
                        int bottom = (int) Math.min(height, end * 32L);
                        var band = roundOut(new IntRect(0, top, width, bottom - top), width, height, constraints);
                        split(result, band, maxW, maxH, maxBytes, layout, constraints.alignX(), constraints.alignY());
                        break;
                    }
                }
            }
            return List.copyOf(coalesceAligned(result, constraints, maxW, maxH, maxBytes));
        }
        if (damage == null || bins.fullFrame) {
            split(result, new IntRect(0, 0, width, height), maxW, maxH, maxBytes, layout,
                    constraints.alignX(), constraints.alignY());
            return List.copyOf(result);
        }
        boolean hasAlignOrMin = constraints.alignX() > 1 || constraints.alignY() > 1
                || constraints.minRegionWidth() > 0 || constraints.minRegionHeight() > 0;
        IntDamageRegion effective;
        if (hasAlignOrMin) {
            var rounded = new ArrayList<IntRect>(damage.size());
            for (var rect : damage.rects()) {
                var expanded = roundOut(rect, width, height, constraints);
                if (!expanded.isEmpty()) rounded.add(expanded);
            }
            effective = IntDamageRegion.of(rounded);
        } else {
            effective = damage;
        }
        if (constraints.mergeOverheadPixels() > 0 || constraints.maxRegions() > 0) {
            int regionCap = constraints.maxRegions() == 0 ? Integer.MAX_VALUE : constraints.maxRegions();
            effective = effective.coalesceForTransfer(constraints.mergeOverheadPixels(), regionCap, maxW, maxH, pixels);
        }
        if (hasAlignOrMin) {
            var rounded = new ArrayList<IntRect>(effective.size());
            for (var rect : effective.rects()) {
                var expanded = roundOut(rect, width, height, constraints);
                if (!expanded.isEmpty()) rounded.add(expanded);
            }
            effective = IntDamageRegion.of(rounded);
        }
        for (var rect : effective.rects()) {
            split(result, rect, maxW, maxH, maxBytes, layout, constraints.alignX(), constraints.alignY());
        }
        return List.copyOf(result);
    }

    /// Merges overlapping bands produced when {@code minRegionHeight} expands adjacent band slices.
    private static List<IntRect> coalesceAligned(List<IntRect> rects, SoftwareRegionConstraints constraints,
                                                 int maxW, int maxH, int maxBytes) {
        if (rects.size() <= 1) return rects;
        boolean overlap = false;
        for (int i = 0; i < rects.size() && !overlap; i++) {
            for (int j = i + 1; j < rects.size(); j++) {
                if (rects.get(i).intersects(rects.get(j))) {
                    overlap = true;
                    break;
                }
            }
        }
        if (!overlap) return rects;
        var disjoint = IntDamageRegion.of(rects);
        var out = new ArrayList<IntRect>(disjoint.size());
        for (var rect : disjoint.rects()) {
            split(out, rect, maxW, maxH, maxBytes, constraints.pixelLayout(),
                    constraints.alignX(), constraints.alignY());
        }
        return out;
    }

    /// Favors wide transfers and aligns internal splits to tile/alignment steps.
    private static void split(List<IntRect> result, IntRect rect, int maxW, int maxH, int maxBytes,
                              SoftwarePixelLayout layout, int alignX, int alignY) {
        if (rect.isEmpty()) return;
        if (fits(rect, maxW, maxH, maxBytes, layout)) {
            result.add(rect);
            return;
        }
        int stepX = alignStep(alignX);
        int stepY = alignStep(alignY);
        int minRowHeight = Math.min(rect.height(), Math.min(maxH, stepY));
        int maxBytesPerRow = Math.max(1, maxBytes / Math.max(1, minRowHeight));
        int maxWidthByBudget = (int) Math.min(Integer.MAX_VALUE,
                ((long) maxBytesPerRow * 8L) / layout.bitsPerPixel());
        int column = Math.min(Math.min(maxW, rect.width()), Math.max(stepX, maxWidthByBudget));
        if (column < rect.width()) {
            int aligned = column / stepX * stepX;
            column = aligned >= stepX ? aligned : Math.min(rect.width(), stepX);
        }
        while (column > stepX && (long) layout.packedRowBytes(column) * minRowHeight > maxBytes) {
            column -= stepX;
        }
        int colRowBytes = Math.max(1, layout.packedRowBytes(column));
        int maxRowsByBudget = Math.max(1, maxBytes / colRowBytes);
        int rows = Math.min(maxH, maxRowsByBudget);
        if (rows < rect.height()) {
            int alignedRows = rows / stepY * stepY;
            if (alignedRows >= stepY) rows = alignedRows;
        }
        for (int y = rect.y(); y < rect.bottom();) {
            int h = Math.min(rows, rect.bottom() - y);
            for (int x = rect.x(); x < rect.right();) {
                int w = Math.min(column, rect.right() - x);
                while (w > 1 && (long) layout.packedRowBytes(w) * h > maxBytes) {
                    w = w > stepX ? w - stepX : w - 1;
                }
                result.add(new IntRect(x, y, w, h));
                x += w;
            }
            y += h;
        }
    }
}
