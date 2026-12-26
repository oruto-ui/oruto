package org.glavo.oruto.render.cpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Logical damage count, physical tile coverage, three-stage presentation timings and buffer synchronization traffic.
/// `renderNanos` measures pure CPU scene flattening, binning, compositing and packing.
/// `acquireWaitNanos` measures time spent waiting to acquire frame or region leases.
/// `submitNanos` measures time spent submitting, syncing or committing completed pixels.
/// `transferRegions` is the number of transfer regions submitted (zero for empty frames).
@NotNullByDefault
@SuppressWarnings("exports")
public record CpuRenderStats(int damageRects, int dirtyTiles, int totalTiles, long renderNanos, long syncedBytes,
                             long acquireWaitNanos, long submitNanos, int transferRegions) {
    /// Before the first successful frame.
    public static final CpuRenderStats EMPTY = new CpuRenderStats(0, 0, 0, 0, 0, 0, 0, 0);

    /// Creates statistics without separate acquire/submit timings or transfer region count.
    public CpuRenderStats(int damageRects, int dirtyTiles, int totalTiles, long renderNanos, long syncedBytes) {
        this(damageRects, dirtyTiles, totalTiles, renderNanos, syncedBytes, 0L, 0L, 0);
    }
}
