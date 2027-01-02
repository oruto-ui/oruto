package org.glavo.oruto.charts.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.ColorScale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// 3D scatter point cloud and bubble trace rendered as a single instanced {@code InstancedMeshNode3D} draw call.
@NotNullByDefault
public final class Scatter3DTrace implements Trace3D {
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
    /// Uniform marker radius in normalized 3D box units.
    private final float markerRadius;
    /// Optional per-point bubble size column.
    private final @Nullable DoubleColumn sizeColumn;
    /// Minimum bubble radius when {@link #sizeColumn} is present.
    private final float minRadius;
    /// Maximum bubble radius when {@link #sizeColumn} is present.
    private final float maxRadius;
    /// Optional continuous per-point scalar color column.
    private final @Nullable DoubleColumn colorColumn;
    /// Color scale paired with {@link #colorColumn}.
    private final ColorScale colorScale;
    /// Whether the color bar is shown when {@link #colorColumn} is set.
    private final boolean showColorBar;
    /// Optional color bar title.
    private final String colorBarTitle;
    /// Optional per-point text labels displayed in hover HUD.
    private final @Nullable CategoryColumn labels;
    /// Optional uniform series color.
    private final @Nullable Color color;
    /// Opacity in {@code [0, 1]}.
    private final float opacity;
    /// Initial visibility flag.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;

    /// Full immutable constructor.
    private Scatter3DTrace(String id, String name, DoubleColumn x, DoubleColumn y, DoubleColumn z,
                           float markerRadius, @Nullable DoubleColumn sizeColumn, float minRadius, float maxRadius,
                           @Nullable DoubleColumn colorColumn, ColorScale colorScale, boolean showColorBar,
                           String colorBarTitle, @Nullable CategoryColumn labels, @Nullable Color color,
                           float opacity, boolean initiallyVisible, boolean showInLegend) {
        if (x.size() != y.size() || x.size() != z.size()) {
            throw new IllegalArgumentException("Scatter3dTrace x, y, z columns must have equal lengths");
        }
        if (sizeColumn != null && sizeColumn.size() != x.size()) {
            throw new IllegalArgumentException("sizeColumn length must match x/y/z length");
        }
        if (colorColumn != null && colorColumn.size() != x.size()) {
            throw new IllegalArgumentException("colorColumn length must match x/y/z length");
        }
        if (labels != null && labels.size() != x.size()) {
            throw new IllegalArgumentException("labels length must match x/y/z length");
        }
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.x = x;
        this.y = y;
        this.z = z;
        this.markerRadius = Math.max(0.004f, markerRadius);
        this.sizeColumn = sizeColumn;
        this.minRadius = Math.max(0.004f, minRadius);
        this.maxRadius = Math.max(this.minRadius, maxRadius);
        this.colorColumn = colorColumn;
        this.colorScale = Objects.requireNonNull(colorScale, "colorScale");
        this.showColorBar = showColorBar;
        this.colorBarTitle = Objects.requireNonNull(colorBarTitle, "colorBarTitle");
        this.labels = labels;
        this.color = color;
        this.opacity = Math.clamp(opacity, 0f, 1f);
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
    }

    /// Creates a 3D scatter trace from three equal-length numeric columns.
    public static Scatter3DTrace of(String name, DoubleColumn x, DoubleColumn y, DoubleColumn z) {
        return new Scatter3DTrace(name, name, x, y, z, 0.032f, null, 0.018f, 0.075f,
                null, ColorScale.VIRIDIS, true, "", null, null, 1f, true, true);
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
    /// Uniform marker radius in normalized box units.
    public float markerRadius() { return markerRadius; }
    /// Optional bubble size column.
    public @Nullable DoubleColumn sizeColumn() { return sizeColumn; }
    /// Minimum mapped bubble radius.
    public float minRadius() { return minRadius; }
    /// Maximum mapped bubble radius.
    public float maxRadius() { return maxRadius; }
    /// Optional continuous color value column.
    public @Nullable DoubleColumn colorColumn() { return colorColumn; }
    /// Color scale for {@link #colorColumn()}.
    public ColorScale colorScale() { return colorScale; }
    /// Whether the color bar should display for continuous coloring.
    public boolean showColorBar() { return showColorBar && colorColumn != null; }
    /// Optional color bar title.
    public String colorBarTitle() { return colorBarTitle; }
    /// Optional per-point text labels.
    public @Nullable CategoryColumn labels() { return labels; }

    /// Returns a copy with an explicit stable identifier.
    public Scatter3DTrace id(String value) {
        return new Scatter3DTrace(value, name, x, y, z, markerRadius, sizeColumn, minRadius, maxRadius,
                colorColumn, colorScale, showColorBar, colorBarTitle, labels, color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy with updated uniform marker radius.
    public Scatter3DTrace markerRadius(float value) {
        return new Scatter3DTrace(id, name, x, y, z, value, sizeColumn, minRadius, maxRadius,
                colorColumn, colorScale, showColorBar, colorBarTitle, labels, color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy mapping per-point radii proportionally from {@code sizes}.
    public Scatter3DTrace sizeColumn(@Nullable DoubleColumn sizes, float minR, float maxR) {
        return new Scatter3DTrace(id, name, x, y, z, markerRadius, sizes, minR, maxR,
                colorColumn, colorScale, showColorBar, colorBarTitle, labels, color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy mapping per-point colors from {@code values} using {@code scale}.
    public Scatter3DTrace colorColumn(@Nullable DoubleColumn values, ColorScale scale) {
        return new Scatter3DTrace(id, name, x, y, z, markerRadius, sizeColumn, minRadius, maxRadius,
                values, scale, showColorBar, colorBarTitle, labels, color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy toggling the right-hand color bar.
    public Scatter3DTrace showColorBar(boolean value) {
        return new Scatter3DTrace(id, name, x, y, z, markerRadius, sizeColumn, minRadius, maxRadius,
                colorColumn, colorScale, value, colorBarTitle, labels, color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy setting the color bar title.
    public Scatter3DTrace colorBarTitle(String value) {
        return new Scatter3DTrace(id, name, x, y, z, markerRadius, sizeColumn, minRadius, maxRadius,
                colorColumn, colorScale, showColorBar, value, labels, color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy attaching per-point hover labels.
    public Scatter3DTrace labels(@Nullable CategoryColumn pointLabels) {
        return new Scatter3DTrace(id, name, x, y, z, markerRadius, sizeColumn, minRadius, maxRadius,
                colorColumn, colorScale, showColorBar, colorBarTitle, pointLabels, color, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy setting an explicit uniform series color.
    public Scatter3DTrace color(@Nullable Color value) {
        return new Scatter3DTrace(id, name, x, y, z, markerRadius, sizeColumn, minRadius, maxRadius,
                colorColumn, colorScale, showColorBar, colorBarTitle, labels, value, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy adjusting opacity in {@code [0, 1]}.
    public Scatter3DTrace opacity(float value) {
        return new Scatter3DTrace(id, name, x, y, z, markerRadius, sizeColumn, minRadius, maxRadius,
                colorColumn, colorScale, showColorBar, colorBarTitle, labels, color, value, initiallyVisible, showInLegend);
    }

    /// Returns a copy setting initial visibility.
    public Scatter3DTrace visible(boolean value) {
        return new Scatter3DTrace(id, name, x, y, z, markerRadius, sizeColumn, minRadius, maxRadius,
                colorColumn, colorScale, showColorBar, colorBarTitle, labels, color, opacity, value, showInLegend);
    }

    /// Returns a copy setting legend inclusion.
    public Scatter3DTrace showInLegend(boolean value) {
        return new Scatter3DTrace(id, name, x, y, z, markerRadius, sizeColumn, minRadius, maxRadius,
                colorColumn, colorScale, showColorBar, colorBarTitle, labels, color, opacity, initiallyVisible, value);
    }
}
