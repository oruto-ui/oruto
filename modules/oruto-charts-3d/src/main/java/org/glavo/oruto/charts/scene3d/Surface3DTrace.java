package org.glavo.oruto.charts.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.ColorScale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Structured 2D scalar surface {@code z = f(x, y)} rendered as a smooth Z-buffered 3D mesh with optional
/// lifted wireframe grid lines and bottom-floor contour projection sheet.
@NotNullByDefault
public final class Surface3DTrace implements Trace3D {
    /// Stable trace identifier.
    private final String id;
    /// Display name.
    private final String name;
    /// Column count along X.
    private final int cols;
    /// Row count along Y.
    private final int rows;
    /// X coordinate values (length == {@link #cols}).
    private final DoubleColumn xCoords;
    /// Y coordinate values (length == {@link #rows}).
    private final DoubleColumn yCoords;
    /// Flat row-major height matrix (length == {@code rows * cols}; {@code NaN} creates holes).
    private final DoubleColumn z;
    /// Continuous color scale used when {@link #solidColor} is null.
    private final ColorScale colorScale;
    /// Optional explicit lower color-scale bound.
    private final @Nullable Double zMinOverride;
    /// Optional explicit upper color-scale bound.
    private final @Nullable Double zMaxOverride;
    /// Optional uniform surface color overriding {@link #colorScale}.
    private final @Nullable Color solidColor;
    /// Whether iso-parameter wireframe grid lines are overlaid above the surface.
    private final boolean showWireframe;
    /// Grid line stride for wireframe rendering ({@code >= 1}).
    private final int wireframeStride;
    /// Whether a flat color-mapped contour projection sheet is rendered on the floor plane.
    private final boolean projectContourFloor;
    /// Whether the color bar is requested.
    private final boolean showColorBar;
    /// Optional color bar title.
    private final String colorBarTitle;
    /// Specular highlight strength.
    private final float specularStrength;
    /// Blinn-Phong shininess exponent.
    private final float shininess;
    /// Opacity in {@code [0, 1]} (values {@code < 1} render in the translucent pass).
    private final float opacity;
    /// Initial visibility flag.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;

    /// Full immutable constructor.
    private Surface3DTrace(String id, String name, int cols, int rows,
                           DoubleColumn xCoords, DoubleColumn yCoords, DoubleColumn z,
                           ColorScale colorScale, @Nullable Double zMinOverride, @Nullable Double zMaxOverride,
                           @Nullable Color solidColor, boolean showWireframe, int wireframeStride,
                           boolean projectContourFloor, boolean showColorBar, String colorBarTitle,
                           float specularStrength, float shininess, float opacity,
                           boolean initiallyVisible, boolean showInLegend) {
        if (cols < 2 || rows < 2) {
            throw new IllegalArgumentException("Surface3dTrace requires at least a 2x2 grid");
        }
        if (xCoords.size() != cols || yCoords.size() != rows || z.size() != rows * cols) {
            throw new IllegalArgumentException("Surface3dTrace dimensions do not match coordinate/z lengths");
        }
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.cols = cols;
        this.rows = rows;
        this.xCoords = xCoords;
        this.yCoords = yCoords;
        this.z = z;
        this.colorScale = Objects.requireNonNull(colorScale, "colorScale");
        this.zMinOverride = zMinOverride;
        this.zMaxOverride = zMaxOverride;
        this.solidColor = solidColor;
        this.showWireframe = showWireframe;
        this.wireframeStride = Math.max(1, wireframeStride);
        this.projectContourFloor = projectContourFloor;
        this.showColorBar = showColorBar;
        this.colorBarTitle = Objects.requireNonNull(colorBarTitle, "colorBarTitle");
        this.specularStrength = Math.max(0f, specularStrength);
        this.shininess = Math.max(1f, shininess);
        this.opacity = Math.clamp(opacity, 0f, 1f);
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
    }

    /// Creates a surface trace over implicit integer coordinates {@code 0..cols-1} and {@code 0..rows-1}.
    public static Surface3DTrace of(String name, int cols, int rows, DoubleColumn z) {
        return of(name, DoubleColumn.range(0.0, 1.0, cols), DoubleColumn.range(0.0, 1.0, rows), z);
    }

    /// Creates a surface trace over explicit X and Y coordinate axes.
    public static Surface3DTrace of(String name, DoubleColumn xCoords, DoubleColumn yCoords, DoubleColumn z) {
        return new Surface3DTrace(name, name, xCoords.size(), yCoords.size(), xCoords, yCoords, z,
                ColorScale.VIRIDIS, null, null, null, false, 2, false, true, "",
                0.30f, 28f, 1f, true, true);
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return solidColor; }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return opacity; }
    @Override public int pointCount() { return z.size(); }

    /// Column count along X.
    public int cols() { return cols; }
    /// Row count along Y.
    public int rows() { return rows; }
    /// X axis grid coordinates.
    public DoubleColumn xCoords() { return xCoords; }
    /// Y axis grid coordinates.
    public DoubleColumn yCoords() { return yCoords; }
    /// Row-major height matrix.
    public DoubleColumn z() { return z; }
    /// Active continuous color scale.
    public ColorScale colorScale() { return colorScale; }
    /// Optional explicit lower bound for color mapping.
    public @Nullable Double zMinOverride() { return zMinOverride; }
    /// Optional explicit upper bound for color mapping.
    public @Nullable Double zMaxOverride() { return zMaxOverride; }
    /// Optional uniform surface color.
    public @Nullable Color solidColor() { return solidColor; }
    /// Whether wireframe overlay is enabled.
    public boolean showWireframe() { return showWireframe; }
    /// Grid line spacing stride for wireframe overlay.
    public int wireframeStride() { return wireframeStride; }
    /// Whether a flat contour sheet is projected onto the bottom floor plane.
    public boolean projectContourFloor() { return projectContourFloor; }
    /// Whether a color bar should be displayed when using {@link #colorScale()}.
    public boolean showColorBar() { return showColorBar && solidColor == null; }
    /// Optional color bar title.
    public String colorBarTitle() { return colorBarTitle; }
    /// Specular highlight intensity.
    public float specularStrength() { return specularStrength; }
    /// Blinn-Phong shininess exponent.
    public float shininess() { return shininess; }

    /// Resolves effective color-scale bounds {@code [min, max]} from overrides or finite {@link #z}.
    public double[] resolveColorBounds() {
        double lo = zMinOverride != null ? zMinOverride : z.min();
        double hi = zMaxOverride != null ? zMaxOverride : z.max();
        if (!Double.isFinite(lo) || !Double.isFinite(hi)) return new double[] {0.0, 1.0};
        if (!(hi > lo)) return new double[] {lo - 0.5, hi + 0.5};
        return new double[] {lo, hi};
    }

    /// Returns a copy with an explicit stable identifier.
    public Surface3DTrace id(String value) {
        return new Surface3DTrace(value, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, showWireframe, wireframeStride, projectContourFloor, showColorBar, colorBarTitle,
                specularStrength, shininess, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy with a different continuous color scale.
    public Surface3DTrace colorScale(ColorScale value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, value, zMinOverride, zMaxOverride,
                solidColor, showWireframe, wireframeStride, projectContourFloor, showColorBar, colorBarTitle,
                specularStrength, shininess, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy pinning explicit color-scale bounds.
    public Surface3DTrace zRange(double zMin, double zMax) {
        if (!Double.isFinite(zMin) || !Double.isFinite(zMax) || !(zMax > zMin)) {
            throw new IllegalArgumentException("Invalid zRange: [" + zMin + ", " + zMax + "]");
        }
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMin, zMax,
                solidColor, showWireframe, wireframeStride, projectContourFloor, showColorBar, colorBarTitle,
                specularStrength, shininess, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy using a uniform solid tint instead of {@link #colorScale()}.
    public Surface3DTrace solidColor(@Nullable Color value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                value, showWireframe, wireframeStride, projectContourFloor, showColorBar, colorBarTitle,
                specularStrength, shininess, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy toggling lifted wireframe grid lines.
    public Surface3DTrace showWireframe(boolean value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, value, wireframeStride, projectContourFloor, showColorBar, colorBarTitle,
                specularStrength, shininess, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy adjusting wireframe grid stride.
    public Surface3DTrace wireframeStride(int value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, showWireframe, value, projectContourFloor, showColorBar, colorBarTitle,
                specularStrength, shininess, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy toggling the flat contour projection sheet on the floor plane.
    public Surface3DTrace projectContourFloor(boolean value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, showWireframe, wireframeStride, value, showColorBar, colorBarTitle,
                specularStrength, shininess, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy toggling the right-hand color bar.
    public Surface3DTrace showColorBar(boolean value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, showWireframe, wireframeStride, projectContourFloor, value, colorBarTitle,
                specularStrength, shininess, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy setting the color bar title.
    public Surface3DTrace colorBarTitle(String value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, showWireframe, wireframeStride, projectContourFloor, showColorBar, value,
                specularStrength, shininess, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy adjusting specular highlight intensity.
    public Surface3DTrace specularStrength(float value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, showWireframe, wireframeStride, projectContourFloor, showColorBar, colorBarTitle,
                value, shininess, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy adjusting Blinn-Phong shininess.
    public Surface3DTrace shininess(float value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, showWireframe, wireframeStride, projectContourFloor, showColorBar, colorBarTitle,
                specularStrength, value, opacity, initiallyVisible, showInLegend);
    }

    /// Returns a copy adjusting trace opacity in {@code [0, 1]}.
    public Surface3DTrace opacity(float value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, showWireframe, wireframeStride, projectContourFloor, showColorBar, colorBarTitle,
                specularStrength, shininess, value, initiallyVisible, showInLegend);
    }

    /// Returns a copy setting initial visibility.
    public Surface3DTrace visible(boolean value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, showWireframe, wireframeStride, projectContourFloor, showColorBar, colorBarTitle,
                specularStrength, shininess, opacity, value, showInLegend);
    }

    /// Returns a copy setting legend inclusion.
    public Surface3DTrace showInLegend(boolean value) {
        return new Surface3DTrace(id, name, cols, rows, xCoords, yCoords, z, colorScale, zMinOverride, zMaxOverride,
                solidColor, showWireframe, wireframeStride, projectContourFloor, showColorBar, colorBarTitle,
                specularStrength, shininess, opacity, initiallyVisible, value);
    }
}
