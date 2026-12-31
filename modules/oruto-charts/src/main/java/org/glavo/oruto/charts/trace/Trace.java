package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.scale.YAxisSlot;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Common immutable contract shared by all Cartesian plot traces.
@NotNullByDefault
public sealed interface Trace permits LineTrace, AreaTrace, ScatterTrace, BarTrace,
        CandlestickTrace, HeatmapTrace, HistogramTrace, BoxPlotTrace,
        WaterfallTrace, ContourTrace, SweepTrace {
    /// Stable identifier used for legend toggling, isolation, and state preservation.
    String id();

    /// Human-readable series name displayed in the legend and hover tooltip.
    String name();

    /// Optional explicit series color; falls back to the plot's {@code ChartPalette} when null.
    @Nullable Color color();

    /// Vertical axis slot ({@link YAxisSlot#PRIMARY} or {@link YAxisSlot#SECONDARY}).
    YAxisSlot yAxis();

    /// Whether the trace starts visible before any legend interaction.
    boolean initiallyVisible();

    /// Whether the trace appears as a toggleable entry in the chart legend.
    boolean showInLegend();

    /// Trace opacity in {@code [0, 1]}.
    float opacity();

    /// Number of logical data points stored in this trace.
    int pointCount();
}
