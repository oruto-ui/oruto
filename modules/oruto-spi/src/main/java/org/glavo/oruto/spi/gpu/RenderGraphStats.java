package org.glavo.oruto.spi.gpu;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Compact snapshot of a compiled frame render graph for diagnostics and DevTools inspection.
@NotNullByDefault
public record RenderGraphStats(
        int totalPasses,
        int culledPasses,
        int transientTexturesRequested,
        int physicalTexturesAllocated,
        long vramSavedBytes,
        @Unmodifiable List<String> passNames,
        @Unmodifiable List<String> resourceEdges
) {
    /// Empty statistics instance used when no frame graph has executed.
    public static final RenderGraphStats EMPTY =
            new RenderGraphStats(0, 0, 0, 0, 0L, List.of(), List.of());

    /// Validates non-negative counts, consistency bounds, and defensively copies string lists.
    public RenderGraphStats {
        Objects.requireNonNull(passNames, "passNames");
        Objects.requireNonNull(resourceEdges, "resourceEdges");
        if (totalPasses < 0) {
            throw new IllegalArgumentException("totalPasses must be non-negative: " + totalPasses);
        }
        if (culledPasses < 0) {
            throw new IllegalArgumentException("culledPasses must be non-negative: " + culledPasses);
        }
        if (culledPasses > totalPasses) {
            throw new IllegalArgumentException(
                    "culledPasses " + culledPasses + " must not exceed totalPasses " + totalPasses);
        }
        if (transientTexturesRequested < 0) {
            throw new IllegalArgumentException(
                    "transientTexturesRequested must be non-negative: " + transientTexturesRequested);
        }
        if (physicalTexturesAllocated < 0) {
            throw new IllegalArgumentException(
                    "physicalTexturesAllocated must be non-negative: " + physicalTexturesAllocated);
        }
        if (physicalTexturesAllocated > transientTexturesRequested) {
            throw new IllegalArgumentException(
                    "physicalTexturesAllocated " + physicalTexturesAllocated
                            + " must not exceed transientTexturesRequested " + transientTexturesRequested);
        }
        if (vramSavedBytes < 0L) {
            throw new IllegalArgumentException("vramSavedBytes must be non-negative: " + vramSavedBytes);
        }
        passNames = List.copyOf(passNames);
        resourceEdges = List.copyOf(resourceEdges);
    }

    /// Returns the number of passes that remained live after dead-pass culling.
    public int executedPasses() {
        return totalPasses - culledPasses;
    }
}
