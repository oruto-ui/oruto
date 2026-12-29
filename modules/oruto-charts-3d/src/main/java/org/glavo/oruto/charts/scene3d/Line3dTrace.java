package org.glavo.oruto.charts.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.ColorScale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// 3D trajectory / polyline trace rendered using {@code GpuTopology.LINES} with {@code NaN} gap breaking
/// and optional continuous per-vertex color mapping.
@NotNullByDefault
public final class Line3dTrace implements Trace3d {
    /// Stable trace identifier.
    private final String id;
    /// Display name.
    private final String name;
    /// X coordinates.
    private final DoubleColumn x;
    /// Y coordinates.
    private final DoubleColumn y;
    /// Z coordinates.
    private final DoubleColumn z;
    /// Optional per-vertex scalar color values.
    private final @Nullable DoubleColumn colorColumn;
    /// Continuous color scale for {@link #colorColumn}.
    private final ColorScale colorScale;
    /// Whether the color bar should display when {@link #colorColumn} is set.
    private final boolean showColorBar;
    /// Optional color bar title.
    private final String colorBarTitle;
    /// Optional uniform line color.
    private final @Nullable Color color;
    /// Opacity in {@code [0, 1]}.
    private final float opacity;
    /// Initial visibility flag.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;

    /// Full immutable constructor.
    private Line3dTrace(String id, String name, DoubleColumn x, DoubleColumn y, DoubleColumn z,
                        @Nullable DoubleColumn colorColumn, ColorScale colorScale, boolean showColorBar,
                        String colorBarTitle, @Nullable Color color, float opacity,
                        boolean initiallyVisible, boolean showInLegend) {
        if (x.size() != y.size() || x.size() != z.size()) {
            throw new IllegalArgumentException("Line3dTrace x, y, z columns must have equal lengths");
        }
        if (colorColumn != null && colorColumn.size() != x.size()) {
            throw new IllegalArgumentException("colorColumn length must match x/y/z length");
        }
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.x = x;
        this.y = y;
        this.z = z;
        this.colorColumn = colorColumn;
        this.colorScale = Objects.requireNonNull(colorScale, "colorScale");
        this.showColorBar = showColorBar;
        this.colorBarTitle = Objects.requireNonNull(colorBarTitle, "colorBarTitle");
        this.color = color;
        this.opacity = Math.clamp(opacity, 0f, 1f);
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
    }

    /// Creates a 3D trajectory trace from three equal-length numeric columns.
    public static Line3dTrace of(String name, DoubleColumn x, DoubleColumn y, DoubleColumn z) {
        return new Line3dTrace(name, name, x, y, z, null, ColorScale.PLASMA, true, "", null, 1f, true, true);
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return color; }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return opacity; }
    @Override public int pointCount() { return x.size(); }

    /// X coordinate column.
    public DoubleColumn x() { return x; }
    /// Y coordinate column.
    public DoubleColumn y() { return y; }
    /// Z coordinate column.
    public DoubleColumn z() { return z; }
    /// Optional per-vertex scalar color column.
    public @Nullable DoubleColumn colorColumn() { return colorColumn; }
    /// Color scale for {@link #colorColumn()}.
    public ColorScale colorScale() { return colorScale; }
    /// Whether the color bar should display when using continuous coloring.
    public boolean showColorBar() { return showColorBar && colorColumn != null; }
    /// Optional color bar title.
    public String colorBarTitle() { return colorBarTitle; }

    /// Returns a copy with an explicit stable identifier.
    public Line3dTrace id(String value) {
        return new Line3dTrace(value, name, x, y, z, colorColumn, colorScale, showColorBar, colorBarTitle,
                color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy coloring trajectory segments continuously from {@code values}.
    public Line3dTrace colorColumn(@Nullable DoubleColumn values, ColorScale scale) {
        return new Line3dTrace(id, name, x, y, z, values, scale, showColorBar, colorBarTitle,
                color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy toggling the right-hand color bar.
    public Line3dTrace showColorBar(boolean value) {
        return new Line3dTrace(id, name, x, y, z, colorColumn, colorScale, value, colorBarTitle,
                color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy setting the color bar title.
    public Line3dTrace colorBarTitle(String value) {
        return new Line3dTrace(id, name, x, y, z, colorColumn, colorScale, showColorBar, value,
                color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy setting a uniform line color.
    public Line3dTrace color(@Nullable Color value) {
        return new Line3dTrace(id, name, x, y, z, colorColumn, colorScale, showColorBar, colorBarTitle,
                value, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy adjusting opacity in {@code [0, 1]}.
    public Line3dTrace opacity(float value) {
        return new Line3dTrace(id, name, x, y, z, colorColumn, colorScale, showColorBar, colorBarTitle,
                color, value, initiallyVisible, showInLegend);
    }

    /// Returns a copy setting initial visibility.
    public Line3dTrace visible(boolean value) {
        return new Line3dTrace(id, name, x, y, z, colorColumn, colorScale, showColorBar, colorBarTitle,
                color, opacity, value, showInLegend);
    }

    /// Returns a copy setting legend inclusion.
    public Line3dTrace showInLegend(boolean value) {
        return new Line3dTrace(id, name, x, y, z, colorColumn, colorScale, showColorBar, colorBarTitle,
                color, opacity, initiallyVisible, value);
    }
}
