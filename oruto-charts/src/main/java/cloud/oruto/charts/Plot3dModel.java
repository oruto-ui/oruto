package cloud.oruto.charts;

import cloud.oruto.charts.scale.AxisRange;
import cloud.oruto.charts.scale.AxisSpec;
import cloud.oruto.charts.scale.ChartPalette;
import cloud.oruto.charts.trace.Line3dTrace;
import cloud.oruto.charts.trace.Mesh3dTrace;
import cloud.oruto.charts.trace.Scatter3dTrace;
import cloud.oruto.charts.trace.Surface3dTrace;
import cloud.oruto.charts.trace.Trace3d;
import cloud.oruto.scene3d.LightRig3d;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable specification for a hardware Z-buffered 3D scientific chart rendered by {@link Chart3D}.
@NotNullByDefault
public final class Plot3dModel {
    /// Optional chart title.
    private final String title;
    /// Optional subtitle.
    private final String subtitle;
    /// X axis specification.
    private final AxisSpec xAxis;
    /// Y axis specification.
    private final AxisSpec yAxis;
    /// Z axis specification (vertical up in scene space).
    private final AxisSpec zAxis;
    /// Normalized scene half-extent along data X.
    private final float aspectX;
    /// Normalized scene half-extent along data Y (depth).
    private final float aspectY;
    /// Normalized scene half-extent along data Z (vertical).
    private final float aspectZ;
    /// Ordered 3D traces.
    private final @Unmodifiable List<Trace3d> traces;
    /// Default categorical color palette.
    private final ChartPalette palette;
    /// Lighting rig applied to lit surfaces and scatter spheres.
    private final LightRig3d lights;
    /// Legend placement relative to the 3D viewport.
    private final LegendPosition legendPosition;
    /// Whether adaptive translucent back-wall planes and grid lines are drawn.
    private final boolean showGridWalls;
    /// Whether 2D projected axis ticks and titles are drawn.
    private final boolean showAxesLabels;
    /// Whether the top-right floating camera ModeBar is displayed.
    private final boolean showModeBar;

    /// Constructs an immutable model from builder fields.
    private Plot3dModel(Builder b) {
        this.title = b.title;
        this.subtitle = b.subtitle;
        this.xAxis = b.xAxis;
        this.yAxis = b.yAxis;
        this.zAxis = b.zAxis;
        this.aspectX = b.aspectX;
        this.aspectY = b.aspectY;
        this.aspectZ = b.aspectZ;
        this.traces = List.copyOf(b.traces);
        this.palette = b.palette;
        this.lights = b.lights;
        this.legendPosition = b.legendPosition;
        this.showGridWalls = b.showGridWalls;
        this.showAxesLabels = b.showAxesLabels;
        this.showModeBar = b.showModeBar;
    }

    /// Creates a new fluent {@link Plot3dModel} builder.
    public static Builder builder() {
        return new Builder();
    }

    /// Chart title string (empty if omitted).
    public String title() { return title; }
    /// Chart subtitle string (empty if omitted).
    public String subtitle() { return subtitle; }
    /// X axis specification.
    public AxisSpec xAxis() { return xAxis; }
    /// Y axis specification.
    public AxisSpec yAxis() { return yAxis; }
    /// Z axis specification.
    public AxisSpec zAxis() { return zAxis; }
    /// Normalized box half-extent for data X.
    public float aspectX() { return aspectX; }
    /// Normalized box half-extent for data Y (scene depth).
    public float aspectY() { return aspectY; }
    /// Normalized box half-extent for data Z (scene height).
    public float aspectZ() { return aspectZ; }
    /// Immutable list of 3D traces.
    public @Unmodifiable List<Trace3d> traces() { return traces; }
    /// Categorical palette.
    public ChartPalette palette() { return palette; }
    /// Active lighting rig.
    public LightRig3d lights() { return lights; }
    /// Legend placement.
    public LegendPosition legendPosition() { return legendPosition; }
    /// Whether adaptive back walls and grid lines render.
    public boolean showGridWalls() { return showGridWalls; }
    /// Whether projected 2D axis tick and title labels render.
    public boolean showAxesLabels() { return showAxesLabels; }
    /// Whether the floating ModeBar renders.
    public boolean showModeBar() { return showModeBar; }

    /// Computes effective {@code (X, Y, Z)} domain ranges across visible traces and builds a {@link Plot3dSpace}.
    public Plot3dSpace computeSpace(Set<String> hiddenIds) {
        AxisRange[] ranges = computeAutoRanges(hiddenIds);
        return new Plot3dSpace(
                ranges[0], ranges[1], ranges[2],
                xAxis.scale(), yAxis.scale(), zAxis.scale(),
                aspectX, aspectY, aspectZ);
    }

    /// Computes effective {@code {xRange, yRange, zRange}} respecting fixed overrides and visible traces.
    public AxisRange[] computeAutoRanges(Set<String> hiddenIds) {
        double xMin = Double.POSITIVE_INFINITY, xMax = Double.NEGATIVE_INFINITY;
        double yMin = Double.POSITIVE_INFINITY, yMax = Double.NEGATIVE_INFINITY;
        double zMin = Double.POSITIVE_INFINITY, zMax = Double.NEGATIVE_INFINITY;

        for (Trace3d trace : traces) {
            if (hiddenIds.contains(trace.id())) continue;
            switch (trace) {
                case Surface3dTrace s -> {
                    xMin = minFinite(xMin, s.xCoords().min());
                    xMax = maxFinite(xMax, s.xCoords().max());
                    yMin = minFinite(yMin, s.yCoords().min());
                    yMax = maxFinite(yMax, s.yCoords().max());
                    zMin = minFinite(zMin, s.z().min());
                    zMax = maxFinite(zMax, s.z().max());
                }
                case Scatter3dTrace sc -> {
                    xMin = minFinite(xMin, sc.x().min());
                    xMax = maxFinite(xMax, sc.x().max());
                    yMin = minFinite(yMin, sc.y().min());
                    yMax = maxFinite(yMax, sc.y().max());
                    zMin = minFinite(zMin, sc.z().min());
                    zMax = maxFinite(zMax, sc.z().max());
                }
                case Line3dTrace l -> {
                    xMin = minFinite(xMin, l.x().min());
                    xMax = maxFinite(xMax, l.x().max());
                    yMin = minFinite(yMin, l.y().min());
                    yMax = maxFinite(yMax, l.y().max());
                    zMin = minFinite(zMin, l.z().min());
                    zMax = maxFinite(zMax, l.z().max());
                }
                case Mesh3dTrace m -> {
                    var b = m.mesh().bounds();
                    if (!b.isEmpty()) {
                        xMin = minFinite(xMin, b.min().x());
                        xMax = maxFinite(xMax, b.max().x());
                        yMin = minFinite(yMin, -b.max().z());
                        yMax = maxFinite(yMax, -b.min().z());
                        zMin = minFinite(zMin, b.min().y());
                        zMax = maxFinite(zMax, b.max().y());
                    }
                }
            }
        }
        return new AxisRange[] {
                resolveAxisRange(xAxis, xMin, xMax),
                resolveAxisRange(yAxis, yMin, yMax),
                resolveAxisRange(zAxis, zMin, zMax)
        };
    }

    /// Resolves a fixed override or safe padded auto range.
    private static AxisRange resolveAxisRange(AxisSpec spec, double lo, double hi) {
        if (spec.fixedRange() != null) return Objects.requireNonNull(spec.fixedRange());
        AxisRange base = AxisRange.safe(lo, hi);
        return base.padded(spec.autoscalePadding());
    }

    /// Finite minimum helper.
    private static double minFinite(double current, double candidate) {
        return Double.isFinite(candidate) ? Math.min(current, candidate) : current;
    }

    /// Finite maximum helper.
    private static double maxFinite(double current, double candidate) {
        return Double.isFinite(candidate) ? Math.max(current, candidate) : current;
    }

    /// Fluent builder producing immutable {@link Plot3dModel} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Optional title.
        private String title = "";
        /// Optional subtitle.
        private String subtitle = "";
        /// X axis spec.
        private AxisSpec xAxis = AxisSpec.of("X").tickCountHint(5);
        /// Y axis spec.
        private AxisSpec yAxis = AxisSpec.of("Y").tickCountHint(5);
        /// Z axis spec.
        private AxisSpec zAxis = AxisSpec.of("Z").tickCountHint(5);
        /// Normalized box half-extents.
        private float aspectX = 1f, aspectY = 1f, aspectZ = 1f;
        /// Collected traces.
        private final List<Trace3d> traces = new ArrayList<>();
        /// Palette.
        private ChartPalette palette = ChartPalette.OKABE_ITO;
        /// Lighting rig.
        private LightRig3d lights = LightRig3d.STUDIO_DEFAULT;
        /// Legend placement.
        private LegendPosition legendPosition = LegendPosition.TOP;
        /// Adaptive back-wall grid toggle.
        private boolean showGridWalls = true;
        /// 2D projected axis labels toggle.
        private boolean showAxesLabels = true;
        /// Floating ModeBar toggle.
        private boolean showModeBar = true;

        /// Default constructor.
        private Builder() {}

        /// Sets the chart title.
        public Builder title(String value) { this.title = Objects.requireNonNull(value); return this; }
        /// Sets the chart subtitle.
        public Builder subtitle(String value) { this.subtitle = Objects.requireNonNull(value); return this; }
        /// Sets the X axis configuration.
        public Builder xAxis(AxisSpec value) { this.xAxis = Objects.requireNonNull(value); return this; }
        /// Sets the Y axis configuration.
        public Builder yAxis(AxisSpec value) { this.yAxis = Objects.requireNonNull(value); return this; }
        /// Sets the Z axis configuration.
        public Builder zAxis(AxisSpec value) { this.zAxis = Objects.requireNonNull(value); return this; }
        /// Sets normalized 3D box half-extents {@code (sx, sy, sz)}.
        public Builder aspectRatio(float sx, float sy, float sz) {
            if (!(sx > 0f && sy > 0f && sz > 0f)) {
                throw new IllegalArgumentException("Aspect ratio extents must be positive");
            }
            this.aspectX = sx;
            this.aspectY = sy;
            this.aspectZ = sz;
            return this;
        }
        /// Appends a single trace.
        public Builder addTrace(Trace3d trace) { this.traces.add(Objects.requireNonNull(trace)); return this; }
        /// Replaces all traces.
        public Builder traces(List<? extends Trace3d> list) {
            this.traces.clear();
            this.traces.addAll(Objects.requireNonNull(list));
            return this;
        }
        /// Sets the categorical palette.
        public Builder palette(ChartPalette value) { this.palette = Objects.requireNonNull(value); return this; }
        /// Sets the lighting rig.
        public Builder lights(LightRig3d value) { this.lights = Objects.requireNonNull(value); return this; }
        /// Sets legend placement.
        public Builder legendPosition(LegendPosition value) { this.legendPosition = Objects.requireNonNull(value); return this; }
        /// Toggles adaptive back-wall planes and grid lines.
        public Builder showGridWalls(boolean value) { this.showGridWalls = value; return this; }
        /// Toggles projected 2D axis tick and title labels.
        public Builder showAxesLabels(boolean value) { this.showAxesLabels = value; return this; }
        /// Toggles the floating camera ModeBar.
        public Builder showModeBar(boolean value) { this.showModeBar = value; return this; }

        /// Builds an immutable {@link Plot3dModel}.
        public Plot3dModel build() {
            return new Plot3dModel(this);
        }
    }
}
