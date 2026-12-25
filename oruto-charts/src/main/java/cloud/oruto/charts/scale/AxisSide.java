package cloud.oruto.charts.scale;

import org.jetbrains.annotations.NotNullByDefault;

/// Side of the plot rectangle where an axis spine and labels are rendered.
@NotNullByDefault
public enum AxisSide {
    /// Horizontal axis below the plot area.
    BOTTOM,
    /// Horizontal axis above the plot area.
    TOP,
    /// Vertical axis on the left edge of the plot area.
    LEFT,
    /// Vertical axis on the right edge of the plot area.
    RIGHT
}
