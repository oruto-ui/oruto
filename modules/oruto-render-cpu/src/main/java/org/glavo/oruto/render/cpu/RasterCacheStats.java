package org.glavo.oruto.render.cpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Diagnostic counters for the opt-in static subtree raster cache inside {@link CPURenderer}.
@NotNullByDefault
public record RasterCacheStats(
        long hits,
        long misses,
        long materializations,
        long evictions,
        int entryCount,
        long retainedBytes,
        long budgetBytes
) {
    /// Empty snapshot with zero retained storage and zero budget.
    public static final RasterCacheStats EMPTY = new RasterCacheStats(0, 0, 0, 0, 0, 0, 0);
}
