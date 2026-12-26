package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.surface.SoftwareRegionConstraints;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/// Splits disjoint tile runs without exceeding the transfer budget.
@NotNullByDefault
final class RegionPartitioner {
    /// No instances.
    private RegionPartitioner() {}

    /// Clips an optional axis limit to the last usable tile edge.
    private static int limit(int extent, int maximum) {
        return maximum == 0 ? extent : Math.min(extent, maximum / 32 * 32);
    }

    /// Whether full rows can be transferred without a column split.
    static boolean bands(int width, SoftwareRegionConstraints constraints) {
        return constraints.fullWidthBandsOnly() && limit(width, constraints.maxRegionWidth()) == width
                && 32L * width * constraints.pixelLayout().bytesPerPixel() <= constraints.maxRegionBytes();
    }

    /// Whether region selection may include tiles outside the initial dirty bitmap.
    static boolean expandsDamage(int width, SoftwareRegionConstraints constraints) {
        return bands(width, constraints) || constraints.mergeOverheadPixels() > 0 || constraints.maxRegions() > 0;
    }

    /// Reuses the exact damage computed for the frame. Null denotes all tiles.
    static @Unmodifiable List<IntRect> partition(TileBins bins, int width, int height,
                                                SoftwareRegionConstraints constraints, @Nullable IntDamageRegion damage) {
        if (bins.dirtyCount == 0) return List.of();
        int pixels = constraints.maxRegionBytes() / constraints.pixelLayout().bytesPerPixel();
        int maxW = limit(width, constraints.maxRegionWidth());
        int maxH = limit(height, constraints.maxRegionHeight());
        var result = new ArrayList<IntRect>();
        if (bands(width, constraints)) {
            int rows = Math.min(Math.ceilDiv(maxH, 32), pixels / width / 32);
            for (int y = bins.top; y < bins.bottom; y += rows) {
                int end = Math.min(bins.bottom, y + rows);
                for (int i = y * bins.pitch; i < end * bins.pitch; i++) {
                    if (bins.isDirty(i)) {
                        int bottom = (int) Math.min(height, end * 32L);
                        result.add(new IntRect(0, y * 32, width, bottom - y * 32));
                        break;
                    }
                }
            }
        } else if (damage == null || bins.fullFrame) {
            split(result, new IntRect(0, 0, width, height), maxW, maxH, pixels);
        } else if (constraints.mergeOverheadPixels() > 0 || constraints.maxRegions() > 0) {
            int regionCap = constraints.maxRegions() == 0 ? Integer.MAX_VALUE : constraints.maxRegions();
            var effective = damage.coalesceForTransfer(constraints.mergeOverheadPixels(), regionCap, maxW, maxH, pixels);
            for (var rect : effective.rects()) split(result, rect, maxW, maxH, pixels);
        } else {
            for (var rect : damage.rects()) split(result, rect, maxW, maxH, pixels);
        }
        return List.copyOf(result);
    }

    /// Favors wide transfers and keeps partial tiles only at the frame edges.
    private static void split(List<IntRect> result, IntRect rect, int maxW, int maxH, int pixels) {
        if (rect.width() <= maxW && rect.height() <= maxH && rect.width() <= pixels / rect.height()) {
            result.add(rect);
            return;
        }
        int column = Math.min(Math.min(maxW, rect.width()), pixels / 32);
        if (column < rect.width()) column = column / 32 * 32;
        int rows = Math.min(maxH, pixels / column / 32 * 32);
        for (int y = rect.y(); y < rect.bottom();) {
            int h = Math.min(rows, rect.bottom() - y);
            for (int x = rect.x(); x < rect.right();) {
                int w = Math.min(column, rect.right() - x);
                result.add(new IntRect(x, y, w, h));
                x += w;
            }
            y += h;
        }
    }
}
