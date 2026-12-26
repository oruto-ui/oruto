package org.glavo.oruto.core.host;

import org.glavo.oruto.render.cpu.CpuRenderStats;
import org.jetbrains.annotations.NotNullByDefault;

/// Measured logical changes, physical tile coverage and synchronization traffic for a presentation.
@NotNullByDefault
@SuppressWarnings("exports")
public record PresentationMetrics(int damageRects, int dirtyTiles, int totalTiles, long syncedBytes) {
    /// No presentation yet.
    public static final PresentationMetrics EMPTY = new PresentationMetrics(0, 0, 0, 0);

    /// Projects a completed software frame into host diagnostics.
    public static PresentationMetrics from(CpuRenderStats stats) {
        return new PresentationMetrics(stats.damageRects(), stats.dirtyTiles(), stats.totalTiles(), stats.syncedBytes());
    }
}
