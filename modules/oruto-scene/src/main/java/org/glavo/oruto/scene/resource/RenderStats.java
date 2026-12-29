package org.glavo.oruto.scene.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Logical damage count, physical tile coverage, three-stage presentation timings, and buffer sync traffic.
/// `renderNanos` measures pure scene flattening, binning, compositing, and packing.
/// `acquireWaitNanos` measures time spent waiting to acquire frame or region leases.
/// `submitNanos` measures time spent submitting, syncing, or committing completed pixels.
/// `transferRegions` is the number of transfer regions submitted (zero for empty frames).
@NotNullByDefault
public record RenderStats(int damageRects, int dirtyTiles, int totalTiles, long renderNanos, long syncedBytes,
                          long acquireWaitNanos, long submitNanos, int transferRegions) {
    /// Snapshot before the first completed frame.
    public static final RenderStats EMPTY = new RenderStats(0, 0, 0, 0, 0, 0, 0, 0);

    /// Creates statistics without separate acquire/submit timings or transfer region count.
    public RenderStats(int damageRects, int dirtyTiles, int totalTiles, long renderNanos, long syncedBytes) {
        this(damageRects, dirtyTiles, totalTiles, renderNanos, syncedBytes, 0L, 0L, 0);
    }
}
