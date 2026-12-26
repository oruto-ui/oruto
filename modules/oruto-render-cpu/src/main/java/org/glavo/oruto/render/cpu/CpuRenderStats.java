package org.glavo.oruto.render.cpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Logical damage count, physical tile coverage, elapsed rendering time and buffer synchronization traffic.
@NotNullByDefault
@SuppressWarnings("exports")
public record CpuRenderStats(int damageRects, int dirtyTiles, int totalTiles, long renderNanos, long syncedBytes) {
    /// Before the first successful frame.
    public static final CpuRenderStats EMPTY = new CpuRenderStats(0, 0, 0, 0, 0);
}
