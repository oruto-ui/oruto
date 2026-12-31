package org.glavo.oruto.charts;

import org.jetbrains.annotations.NotNullByDefault;

/// Primary drag interaction tool active inside a {@link CartesianChartWidget} plot area.
@NotNullByDefault
public enum ChartTool {
    /// Dragging draws a selection rectangle to perform smart 1D/2D zoom.
    ZOOM_BOX,
    /// Dragging translates the visible X and Y axis ranges.
    PAN,
    /// Dragging draws a brushing marquee selecting interior data points.
    BOX_SELECT
}
