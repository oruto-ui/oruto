package org.glavo.oruto.charts.trace;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.StreamingSeries;
import org.glavo.oruto.charts.data.StreamingUpdateMode;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.YAxisSlot;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Real-time circular-sweep oscilloscope/telemetry trace backed directly by a {@link StreamingSeries}
/// in {@link StreamingUpdateMode#SWEEP} mode. Supplying a fixed {@link #yRangeHint()} keeps axes stable
/// so incremental updates rebuild only the narrow X-axis DisplayList buckets touched by the write head.
@NotNullByDefault
public record SweepTrace(
        String id,
        String name,
        StreamingSeries series,
        @Nullable Color color,
        YAxisSlot yAxis,
        float strokeWidth,
        float opacity,
        boolean initiallyVisible,
        boolean showInLegend,
        boolean showCursor,
        float cursorRadius,
        @Nullable AxisRange yRangeHint
) implements Trace {
    /// Validates non-null metadata, {@code SWEEP} series mode, and finite positive styling parameters.
    public SweepTrace {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(yAxis, "yAxis");
        if (series.updateMode() != StreamingUpdateMode.SWEEP) {
            throw new IllegalArgumentException("SweepTrace requires a StreamingSeries in SWEEP mode");
        }
        if (!Float.isFinite(strokeWidth) || strokeWidth <= 0f) {
            throw new IllegalArgumentException("strokeWidth must be finite and positive: " + strokeWidth);
        }
        if (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f) {
            throw new IllegalArgumentException("opacity must be in [0, 1]: " + opacity);
        }
        if (!Float.isFinite(cursorRadius) || cursorRadius < 0f) {
            throw new IllegalArgumentException("cursorRadius must be finite and non-negative: " + cursorRadius);
        }
    }

    /// Creates a sweep trace with default stroke, primary Y axis, legend entry, and write-head cursor dot.
    public static SweepTrace of(String id, String name, StreamingSeries series) {
        return new SweepTrace(id, name, series, null, YAxisSlot.PRIMARY, 2f, 1f,
                true, true, true, 3.5f, null);
    }

    /// Returns a copy with an explicit series color.
    public SweepTrace withColor(@Nullable Color next) {
        return new SweepTrace(id, name, series, next, yAxis, strokeWidth, opacity,
                initiallyVisible, showInLegend, showCursor, cursorRadius, yRangeHint);
    }

    /// Returns a copy assigned to the given vertical axis slot.
    public SweepTrace withYAxis(YAxisSlot next) {
        return new SweepTrace(id, name, series, color, next, strokeWidth, opacity,
                initiallyVisible, showInLegend, showCursor, cursorRadius, yRangeHint);
    }

    /// Returns a copy with the requested line stroke width in logical pixels.
    public SweepTrace withStrokeWidth(float next) {
        return new SweepTrace(id, name, series, color, yAxis, next, opacity,
                initiallyVisible, showInLegend, showCursor, cursorRadius, yRangeHint);
    }

    /// Returns a copy toggling the write-head cursor marker dot.
    public SweepTrace withShowCursor(boolean next) {
        return new SweepTrace(id, name, series, color, yAxis, strokeWidth, opacity,
                initiallyVisible, showInLegend, next, cursorRadius, yRangeHint);
    }

    /// Returns a copy setting the write-head cursor marker radius in logical pixels.
    public SweepTrace withCursorRadius(float next) {
        return new SweepTrace(id, name, series, color, yAxis, strokeWidth, opacity,
                initiallyVisible, showInLegend, showCursor, next, yRangeHint);
    }

    /// Returns a copy fixing the recommended Y-axis range to avoid full-plot rescaling on every sample.
    public SweepTrace withYRange(@Nullable AxisRange next) {
        return new SweepTrace(id, name, series, color, yAxis, strokeWidth, opacity,
                initiallyVisible, showInLegend, showCursor, cursorRadius, next);
    }

    /// Returns a copy controlling legend visibility.
    public SweepTrace withShowInLegend(boolean next) {
        return new SweepTrace(id, name, series, color, yAxis, strokeWidth, opacity,
                initiallyVisible, next, showCursor, cursorRadius, yRangeHint);
    }

    /// Returns the number of written samples currently held by {@link #series()}.
    @Override
    public int pointCount() {
        return series.size();
    }
}
