package org.glavo.oruto.core.host;

import org.glavo.oruto.render.cpu.CpuRenderStats;
import org.jetbrains.annotations.NotNullByDefault;

/// Measured logical changes, physical tile coverage, three-stage presentation timings and synchronization traffic.
@NotNullByDefault
@SuppressWarnings("exports")
public record PresentationMetrics(int damageRects, int dirtyTiles, int totalTiles, long syncedBytes,
                                  long acquireWaitNanos, long rasterNanos, long submitNanos, int transferRegions) {
    /// No presentation yet.
    public static final PresentationMetrics EMPTY = new PresentationMetrics(0, 0, 0, 0, 0, 0, 0, 0);

    /// Creates metrics without separate acquire/raster/submit timings or transfer region count.
    public PresentationMetrics(int damageRects, int dirtyTiles, int totalTiles, long syncedBytes) {
        this(damageRects, dirtyTiles, totalTiles, syncedBytes, 0L, 0L, 0L, 0);
    }

    /// Projects a completed software frame into host diagnostics.
    public static PresentationMetrics from(CpuRenderStats stats) {
        return new PresentationMetrics(stats.damageRects(), stats.dirtyTiles(), stats.totalTiles(), stats.syncedBytes(),
                stats.acquireWaitNanos(), stats.renderNanos(), stats.submitNanos(), stats.transferRegions());
    }
}
