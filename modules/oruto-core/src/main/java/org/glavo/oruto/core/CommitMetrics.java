package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;

/// Work performed for the latest successfully published frame.
@SuppressWarnings("exports")
@NotNullByDefault
public record CommitMetrics(int styleResolvedNodes, int layoutVisitedNodes, int layoutMeasuredNodes,
                            int layoutPlacedNodes, int projectedNodes, int recordedDisplayLists,
                            boolean hitTestRebuilt) {
    /// Counters before the first published frame.
    public static final CommitMetrics EMPTY = new CommitMetrics(0, 0, 0, 0, 0, 0, false);
}
