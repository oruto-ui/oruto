package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Read-only prefetch telemetry snapshot exposed by virtualized viewports.
@NotNullByDefault
public record VirtualPrefetchStats(
        long prefetchedSlots,
        long prefetchHits,
        long directionReversals,
        long deferredPasses
) {
    /// Initial empty telemetry snapshot.
    public static final VirtualPrefetchStats ZERO = new VirtualPrefetchStats(0L, 0L, 0L, 0L);
}
