package org.glavo.oruto.charts.scene3d;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Common immutable contract shared by all 3D scientific chart traces rendered inside {@code Chart3DWidget}.
@NotNullByDefault
public sealed interface Trace3D permits Surface3DTrace, Scatter3DTrace, Line3DTrace, Mesh3DTrace {
    /// Stable identifier used for legend toggling, isolation, and ray-pick correlation.
    String id();

    /// Human-readable series name displayed in the legend and hover HUD.
    String name();

    /// Optional explicit series color; falls back to the plot's {@code ChartPalette} when null.
    @Nullable Color color();

    /// Whether the trace starts visible before any legend interaction.
    boolean initiallyVisible();

    /// Whether the trace appears as a toggleable entry in the chart legend.
    boolean showInLegend();

    /// Trace opacity in {@code [0, 1]}.
    float opacity();

    /// Number of logical data points or grid samples stored in this trace.
    int pointCount();
}
