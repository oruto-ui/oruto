package org.glavo.oruto.charts;

import org.glavo.oruto.charts.scale.AxisRange;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable brush-selection snapshot capturing data bounds and matched point indices per trace.
@NotNullByDefault
public record ChartSelection(
        AxisRange xBounds,
        AxisRange yBounds,
        @Nullable AxisRange secondaryYBounds,
        @Unmodifiable Map<String, int @Unmodifiable []> indicesByTrace) {

    /// Shared empty index array returned when a trace has no selected points.
    private static final int @Unmodifiable [] EMPTY_INDICES = new int[0];

    /// Defensively copies map entries and primitive index arrays.
    public ChartSelection {
        Objects.requireNonNull(xBounds, "xBounds");
        Objects.requireNonNull(yBounds, "yBounds");
        Objects.requireNonNull(indicesByTrace, "indicesByTrace");
        var copy = new LinkedHashMap<String, int[]>(indicesByTrace.size());
        for (var entry : indicesByTrace.entrySet()) {
            if (entry.getValue().length > 0) {
                copy.put(entry.getKey(), entry.getValue().clone());
            }
        }
        indicesByTrace = Collections.unmodifiableMap(copy);
    }

    /// Total number of selected points across all traces.
    public int totalSelectedPoints() {
        int total = 0;
        for (int[] arr : indicesByTrace.values()) {
            total += arr.length;
        }
        return total;
    }

    /// True when no trace contains any selected points.
    public boolean isEmpty() {
        return indicesByTrace.isEmpty();
    }

    /// Returns selected point indices for {@code traceId}, or an empty array if none.
    public int @Unmodifiable [] indicesFor(String traceId) {
        @Nullable int[] arr = indicesByTrace.get(traceId);
        return arr != null ? arr.clone() : EMPTY_INDICES;
    }

    /// Checks whether {@code index} in {@code traceId} is currently selected (assumes sorted indices).
    boolean contains(String traceId, int index) {
        @Nullable int[] arr = indicesByTrace.get(traceId);
        if (arr == null || arr.length == 0) return false;
        return java.util.Arrays.binarySearch(arr, index) >= 0;
    }
}
