package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable directed flow edge connecting two distinct nodes in a {@link SankeyModel}.
@NotNullByDefault
public record SankeyLink(String sourceId, String targetId, double value,
                         @Nullable String label, @Nullable Color color) {
    /// Validates distinct endpoints and strictly positive finite flow value.
    public SankeyLink {
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(targetId, "targetId");
        if (sourceId.equals(targetId)) {
            throw new IllegalArgumentException("SankeyLink cannot connect a node to itself: " + sourceId);
        }
        if (!Double.isFinite(value) || !(value > 0.0)) {
            throw new IllegalArgumentException("SankeyLink value must be finite and > 0: " + value);
        }
    }

    /// Creates a directed flow link using the source node's color.
    public static SankeyLink of(String sourceId, String targetId, double value) {
        return new SankeyLink(sourceId, targetId, value, null, null);
    }

    /// Creates a labeled directed flow link.
    public static SankeyLink of(String sourceId, String targetId, double value, String label) {
        return new SankeyLink(sourceId, targetId, value, label, null);
    }
}
