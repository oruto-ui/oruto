package org.glavo.oruto.charts;

import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.ChartPalette;
import org.glavo.oruto.charts.scale.LogScale;
import org.glavo.oruto.charts.trace.Line3dTrace;
import org.glavo.oruto.charts.trace.Mesh3dTrace;
import org.glavo.oruto.charts.trace.Scatter3dTrace;
import org.glavo.oruto.charts.trace.Surface3dTrace;
import org.glavo.oruto.charts.trace.Trace3d;
import org.glavo.oruto.scene3d.LightRig3d;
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

    /// Computes effective {@code {xRange, yRange, zRange}} respecting fixed overrides, log scales, and visible traces.
    public AxisRange[] computeAutoRanges(Set<String> hiddenIds) {
        boolean xLog = xAxis.scale() instanceof LogScale;
        boolean yLog = yAxis.scale() instanceof LogScale;
        boolean zLog = zAxis.scale() instanceof LogScale;
        double xMin = Double.POSITIVE_INFINITY, xMax = Double.NEGATIVE_INFINITY;
        double yMin = Double.POSITIVE_INFINITY, yMax = Double.NEGATIVE_INFINITY;
        double zMin = Double.POSITIVE_INFINITY, zMax = Double.NEGATIVE_INFINITY;
        boolean hasDataTrace = false;

        for (Trace3d trace : traces) {
            if (hiddenIds.contains(trace.id())) continue;
            switch (trace) {
                case Surface3dTrace s -> {
                    hasDataTrace = true;
                    double[] bx = columnBounds(s.xCoords(), xLog);
                    double[] by = columnBounds(s.yCoords(), yLog);
                    double[] bz = columnBounds(s.z(), zLog);
                    xMin = minFinite(xMin, bx[0]); xMax = maxFinite(xMax, bx[1]);
                    yMin = minFinite(yMin, by[0]); yMax = maxFinite(yMax, by[1]);
                    zMin = minFinite(zMin, bz[0]); zMax = maxFinite(zMax, bz[1]);
                }
                case Scatter3dTrace sc -> {
                    hasDataTrace = true;
                    double[] bx = columnBounds(sc.x(), xLog);
                    double[] by = columnBounds(sc.y(), yLog);
                    double[] bz = columnBounds(sc.z(), zLog);
                    xMin = minFinite(xMin, bx[0]); xMax = maxFinite(xMax, bx[1]);
                    yMin = minFinite(yMin, by[0]); yMax = maxFinite(yMax, by[1]);
                    zMin = minFinite(zMin, bz[0]); zMax = maxFinite(zMax, bz[1]);
                }
                case Line3dTrace l -> {
                    hasDataTrace = true;
                    double[] bx = columnBounds(l.x(), xLog);
                    double[] by = columnBounds(l.y(), yLog);
                    double[] bz = columnBounds(l.z(), zLog);
                    xMin = minFinite(xMin, bx[0]); xMax = maxFinite(xMax, bx[1]);
                    yMin = minFinite(yMin, by[0]); yMax = maxFinite(yMax, by[1]);
                    zMin = minFinite(zMin, bz[0]); zMax = maxFinite(zMax, bz[1]);
                }
                case Mesh3dTrace ignored -> {}
            }
        }
        // Only fall back to scene-space Mesh3dTrace bounds when no data-space traces define the domain.
        if (!hasDataTrace) {
            for (Trace3d trace : traces) {
                if (hiddenIds.contains(trace.id())) continue;
                if (trace instanceof Mesh3dTrace m) {
                    var b = m.mesh().bounds();
                    if (!b.isEmpty()) {
                        xMin = minValid(xMin, b.min().x(), xLog);
                        xMax = maxValid(xMax, b.max().x(), xLog);
                        yMin = minValid(yMin, -b.max().z(), yLog);
                        yMax = maxValid(yMax, -b.min().z(), yLog);
                        zMin = minValid(zMin, b.min().y(), zLog);
                        zMax = maxValid(zMax, b.max().y(), zLog);
                    }
                }
            }
        }
        return new AxisRange[] {
                resolveAxisRange(xAxis, xMin, xMax, xLog),
                resolveAxisRange(yAxis, yMin, yMax, yLog),
                resolveAxisRange(zAxis, zMin, zMax, zLog)
        };
    }

    /// Scans finite (and strictly positive when logarithmic) bounds of {@code col}.
    private static double[] columnBounds(DoubleColumn col, boolean isLog) {
        if (!isLog) {
            return new double[] {col.min(), col.max()};
        }
        double lo = Double.POSITIVE_INFINITY;
        double hi = Double.NEGATIVE_INFINITY;
        int n = col.size();
        for (int i = 0; i < n; i++) {
            double v = col.get(i);
            if (Double.isFinite(v) && v > 0.0) {
                if (v < lo) lo = v;
                if (v > hi) hi = v;
            }
        }
        return new double[] {lo, hi};
    }

    /// Resolves a fixed override or safe padded auto range respecting logarithmic positivity.
    private static AxisRange resolveAxisRange(AxisSpec spec, double lo, double hi, boolean isLog) {
        if (spec.fixedRange() != null) return Objects.requireNonNull(spec.fixedRange());
        if (isLog) {
            if (!Double.isFinite(lo) || !Double.isFinite(hi) || !(lo > 0.0)) {
                return new AxisRange(1.0, 10.0);
            }
            double safeHi = hi > lo ? hi : lo * 10.0;
            double lnLo = Math.log(lo);
            double lnHi = Math.log(safeHi);
            double pad = (lnHi - lnLo) * spec.autoscalePadding();
            double outLo = Math.exp(lnLo - pad);
            double outHi = Math.exp(lnHi + pad);
            return outLo > 0.0 && outHi > outLo && Double.isFinite(outLo) && Double.isFinite(outHi)
                    ? new AxisRange(outLo, outHi)
                    : new AxisRange(lo, safeHi);
        }
        AxisRange base = AxisRange.safe(lo, hi);
        return base.padded(spec.autoscalePadding());
    }

    /// Scale-aware finite minimum helper.
    private static double minValid(double current, double candidate, boolean isLog) {
        return Double.isFinite(candidate) && (!isLog || candidate > 0.0) ? Math.min(current, candidate) : current;
    }

    /// Scale-aware finite maximum helper.
    private static double maxValid(double current, double candidate, boolean isLog) {
        return Double.isFinite(candidate) && (!isLog || candidate > 0.0) ? Math.max(current, candidate) : current;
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
