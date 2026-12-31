package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.scale.CategoryScale;
import org.glavo.oruto.charts.scale.ChartPalette;
import org.glavo.oruto.charts.scale.LogScale;
import org.glavo.oruto.charts.scale.YAxisSlot;
import org.glavo.oruto.charts.trace.AreaTrace;
import org.glavo.oruto.charts.trace.BarMode;
import org.glavo.oruto.charts.trace.BarTrace;
import org.glavo.oruto.charts.trace.BoxPlotTrace;
import org.glavo.oruto.charts.trace.CandlestickTrace;
import org.glavo.oruto.charts.trace.ContourTrace;
import org.glavo.oruto.charts.trace.HeatmapTrace;
import org.glavo.oruto.charts.trace.HistogramTrace;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.charts.trace.ReferenceAnnotation;
import org.glavo.oruto.charts.trace.ScatterTrace;
import org.glavo.oruto.charts.trace.SweepTrace;
import org.glavo.oruto.charts.trace.Trace;
import org.glavo.oruto.charts.trace.WaterfallTrace;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable specification of a Cartesian plot including axes, traces, annotations, palette, and chrome options.
@NotNullByDefault
public final class CartesianPlotModel {
    /// Computed automatic ranges for X, primary Y, and optional secondary Y axes.
    @NotNullByDefault
    public record AutoRanges(AxisRange x, AxisRange y, @Nullable AxisRange secondaryY) {}

    /// Main plot title (empty if omitted).
    private final String title;
    /// Optional subtitle below the main title.
    private final String subtitle;
    /// Horizontal axis specification.
    private final AxisSpec xAxis;
    /// Primary left-hand vertical axis specification.
    private final AxisSpec yAxis;
    /// Optional secondary right-hand vertical axis specification.
    private final @Nullable AxisSpec secondaryYAxis;
    /// Ordered trace list rendered back-to-front.
    private final @Unmodifiable List<Trace> traces;
    /// Reference threshold lines and shaded zones.
    private final @Unmodifiable List<ReferenceAnnotation> annotations;
    /// Layout mode for multiple bar traces.
    private final BarMode barMode;
    /// Categorical fallback color cycle.
    private final ChartPalette palette;
    /// Legend placement.
    private final LegendPosition legendPosition;
    /// Whether the interactive ModeBar is enabled.
    private final boolean showModeBar;
    /// Whether the unified hover crosshair and tooltip are enabled.
    private final boolean showCrosshair;

    /// Freezes a built plot model.
    private CartesianPlotModel(Builder b) {
        this.title = b.title;
        this.subtitle = b.subtitle;
        this.xAxis = b.xAxis;
        this.yAxis = b.yAxis;
        this.secondaryYAxis = b.secondaryYAxis;
        this.traces = List.copyOf(b.traces);
        this.annotations = List.copyOf(b.annotations);
        this.barMode = b.barMode;
        this.palette = b.palette;
        this.legendPosition = b.legendPosition;
        this.showModeBar = b.showModeBar;
        this.showCrosshair = b.showCrosshair;
    }

    /// Starts a new plot model builder.
    public static Builder builder() {
        return new Builder();
    }

    /// Plot title (empty if omitted).
    public String title() { return title; }
    /// Plot subtitle (empty if omitted).
    public String subtitle() { return subtitle; }
    /// Horizontal axis configuration.
    public AxisSpec xAxis() { return xAxis; }
    /// Primary vertical axis configuration.
    public AxisSpec yAxis() { return yAxis; }
    /// Optional secondary vertical axis configuration.
    public @Nullable AxisSpec secondaryYAxis() { return secondaryYAxis; }
    /// Immutable trace list.
    public @Unmodifiable List<Trace> traces() { return traces; }
    /// Immutable reference annotations.
    public @Unmodifiable List<ReferenceAnnotation> annotations() { return annotations; }
    /// Bar series grouping/stacking mode.
    public BarMode barMode() { return barMode; }
    /// Categorical fallback palette.
    public ChartPalette palette() { return palette; }
    /// Legend placement.
    public LegendPosition legendPosition() { return legendPosition; }
    /// Whether the floating ModeBar is shown on interactive charts.
    public boolean showModeBar() { return showModeBar; }
    /// Whether hover crosshair and unified tooltip are enabled.
    public boolean showCrosshair() { return showCrosshair; }

    /// True when a secondary Y axis is configured or any trace/annotation references {@link YAxisSlot#SECONDARY}.
    public boolean hasSecondaryYAxis() {
        if (secondaryYAxis != null) return true;
        for (var trace : traces) {
            if (trace.yAxis() == YAxisSlot.SECONDARY) return true;
        }
        for (var ann : annotations) {
            if (ann.yAxis() == YAxisSlot.SECONDARY) return true;
        }
        return false;
    }

    /// Returns the effective secondary Y axis configuration when {@link #hasSecondaryYAxis()} is true.
    public @Nullable AxisSpec effectiveSecondaryYAxis() {
        if (secondaryYAxis != null) return secondaryYAxis;
        return hasSecondaryYAxis() ? AxisSpec.linear().showGridLines(false) : null;
    }

    /// Resolves the effective display color of the trace at {@code traceIndex}.
    public Color colorOf(int traceIndex) {
        @Nullable Color explicit = traces.get(traceIndex).color();
        return explicit != null ? explicit : palette.colorAt(traceIndex);
    }

    /// Computes initial hidden trace IDs from each trace's {@link Trace#initiallyVisible()} flag.
    public @Unmodifiable Set<String> initialHiddenTraceIds() {
        var hidden = new java.util.LinkedHashSet<String>();
        for (var trace : traces) {
            if (!trace.initiallyVisible()) hidden.add(trace.id());
        }
        return Set.copyOf(hidden);
    }

    /// Computes autoscaled X, primary Y, and secondary Y ranges over all non-hidden traces and annotations.
    public AutoRanges computeAutoRanges(Set<String> hiddenTraceIds) {
        boolean xLog = xAxis.scale() instanceof LogScale;
        boolean yLog = yAxis.scale() instanceof LogScale;
        @Nullable AxisSpec y2Spec = effectiveSecondaryYAxis();
        boolean y2Log = y2Spec != null && y2Spec.scale() instanceof LogScale;

        double xMin = Double.POSITIVE_INFINITY, xMax = Double.NEGATIVE_INFINITY;
        double yMin = Double.POSITIVE_INFINITY, yMax = Double.NEGATIVE_INFINITY;
        double y2Min = Double.POSITIVE_INFINITY, y2Max = Double.NEGATIVE_INFINITY;

        boolean hasBar = false;
        boolean hasBarY2 = false;
        @Nullable LongDoubleMap posStack = null, negStack = null;
        @Nullable LongDoubleMap posStack2 = null, negStack2 = null;

        for (var trace : traces) {
            if (hiddenTraceIds.contains(trace.id())) continue;
            boolean secondary = trace.yAxis() == YAxisSlot.SECONDARY;
            boolean targetLog = secondary ? y2Log : yLog;

            switch (trace) {
                case LineTrace line -> {
                    int n = line.pointCount();
                    DoubleColumn xs = line.x(), ys = line.y();
                    for (int i = 0; i < n; i++) {
                        double xv = xs.get(i), yv = ys.get(i);
                        if (!validCoord(xv, xLog) || !validCoord(yv, targetLog)) continue;
                        if (xv < xMin) xMin = xv;
                        if (xv > xMax) xMax = xv;
                        if (secondary) {
                            if (yv < y2Min) y2Min = yv;
                            if (yv > y2Max) y2Max = yv;
                        } else {
                            if (yv < yMin) yMin = yv;
                            if (yv > yMax) yMax = yv;
                        }
                    }
                }
                case AreaTrace area -> {
                    int n = area.pointCount();
                    DoubleColumn xs = area.x(), ys = area.y();
                    @Nullable DoubleColumn lower = area.yLower();
                    for (int i = 0; i < n; i++) {
                        double xv = xs.get(i), yv = ys.get(i);
                        if (!validCoord(xv, xLog)) continue;
                        if (xv < xMin) xMin = xv;
                        if (xv > xMax) xMax = xv;
                        if (validCoord(yv, targetLog)) {
                            if (secondary) {
                                if (yv < y2Min) y2Min = yv;
                                if (yv > y2Max) y2Max = yv;
                            } else {
                                if (yv < yMin) yMin = yv;
                                if (yv > yMax) yMax = yv;
                            }
                        }
                        if (lower != null) {
                            double lv = lower.get(i);
                            if (validCoord(lv, targetLog)) {
                                if (secondary) {
                                    if (lv < y2Min) y2Min = lv;
                                    if (lv > y2Max) y2Max = lv;
                                } else {
                                    if (lv < yMin) yMin = lv;
                                    if (lv > yMax) yMax = lv;
                                }
                            }
                        } else if (!targetLog && Double.isFinite(area.baseline())) {
                            double bv = area.baseline();
                            if (secondary) {
                                if (bv < y2Min) y2Min = bv;
                                if (bv > y2Max) y2Max = bv;
                            } else {
                                if (bv < yMin) yMin = bv;
                                if (bv > yMax) yMax = bv;
                            }
                        }
                    }
                }
                case ScatterTrace scatter -> {
                    int n = scatter.pointCount();
                    DoubleColumn xs = scatter.x(), ys = scatter.y();
                    for (int i = 0; i < n; i++) {
                        double xv = xs.get(i), yv = ys.get(i);
                        if (!validCoord(xv, xLog) || !validCoord(yv, targetLog)) continue;
                        if (xv < xMin) xMin = xv;
                        if (xv > xMax) xMax = xv;
                        if (secondary) {
                            if (yv < y2Min) y2Min = yv;
                            if (yv > y2Max) y2Max = yv;
                        } else {
                            if (yv < yMin) yMin = yv;
                            if (yv > yMax) yMax = yv;
                        }
                    }
                }
                case BarTrace bar -> {
                    if (secondary) hasBarY2 = true;
                    else hasBar = true;
                    int n = bar.pointCount();
                    DoubleColumn xs = bar.x(), ys = bar.y();
                    for (int i = 0; i < n; i++) {
                        double xv = xs.get(i), yv = ys.get(i);
                        if (!validCoord(xv, xLog) || !validCoord(yv, targetLog)) continue;
                        if (xv - 0.5 < xMin) xMin = xv - 0.5;
                        if (xv + 0.5 > xMax) xMax = xv + 0.5;
                        if (barMode == BarMode.STACK && !targetLog) {
                            long key = Math.round(xv * 1e4);
                            boolean positive = yv >= 0.0;
                            @Nullable LongDoubleMap stack = secondary
                                    ? (positive ? posStack2 : negStack2)
                                    : (positive ? posStack : negStack);
                            if (stack == null) {
                                stack = new LongDoubleMap(Math.clamp(n, 16, 1024));
                                if (secondary) {
                                    if (positive) posStack2 = stack;
                                    else negStack2 = stack;
                                } else {
                                    if (positive) posStack = stack;
                                    else negStack = stack;
                                }
                            }
                            yv = stack.addAndGet(key, yv);
                        }
                        if (secondary) {
                            if (yv < y2Min) y2Min = yv;
                            if (yv > y2Max) y2Max = yv;
                        } else {
                            if (yv < yMin) yMin = yv;
                            if (yv > yMax) yMax = yv;
                        }
                    }
                }
                case CandlestickTrace candle -> {
                    int n = candle.pointCount();
                    DoubleColumn xs = candle.x(), hiCol = candle.high(), loCol = candle.low();
                    double halfStep = medianHalfStep(xs);
                    for (int i = 0; i < n; i++) {
                        double xv = xs.get(i), lo = loCol.get(i), hi = hiCol.get(i);
                        if (!validCoord(xv, xLog)) continue;
                        if (xv - halfStep < xMin) xMin = xv - halfStep;
                        if (xv + halfStep > xMax) xMax = xv + halfStep;
                        if (validCoord(lo, targetLog)) {
                            if (secondary) { if (lo < y2Min) y2Min = lo; }
                            else { if (lo < yMin) yMin = lo; }
                        }
                        if (validCoord(hi, targetLog)) {
                            if (secondary) { if (hi > y2Max) y2Max = hi; }
                            else { if (hi > yMax) yMax = hi; }
                        }
                    }
                }
                case HeatmapTrace heat -> {
                    DoubleColumn xs = heat.xCenters(), ys = heat.yCenters();
                    double hx = medianHalfStep(xs);
                    double hy = medianHalfStep(ys);
                    if (xs.finiteCount() > 0) {
                        if (xs.min() - hx < xMin) xMin = xs.min() - hx;
                        if (xs.max() + hx > xMax) xMax = xs.max() + hx;
                    }
                    if (ys.finiteCount() > 0) {
                        double lo = ys.min() - hy, hi = ys.max() + hy;
                        if (secondary) {
                            if (lo < y2Min) y2Min = lo;
                            if (hi > y2Max) y2Max = hi;
                        } else {
                            if (lo < yMin) yMin = lo;
                            if (hi > yMax) yMax = hi;
                        }
                    }
                }
                case HistogramTrace hist -> {
                    int bins = hist.binCount();
                    if (bins > 0) {
                        double minE = hist.minEdge(), maxE = hist.maxEdge();
                        if (validCoord(minE, xLog) && minE < xMin) xMin = minE;
                        if (validCoord(maxE, xLog) && maxE > xMax) xMax = maxE;
                        if (!targetLog) {
                            if (secondary) { if (0.0 < y2Min) y2Min = 0.0; }
                            else { if (0.0 < yMin) yMin = 0.0; }
                        }
                        for (int b = 0; b < bins; b++) {
                            double v = hist.binValue(b);
                            if (!validCoord(v, targetLog)) continue;
                            if (secondary) {
                                if (v < y2Min) y2Min = v;
                                if (v > y2Max) y2Max = v;
                            } else {
                                if (v < yMin) yMin = v;
                                if (v > yMax) yMax = v;
                            }
                        }
                    }
                }
                case BoxPlotTrace box -> {
                    for (var s : box.boxes()) {
                        if (s.sampleCount() == 0) continue;
                        double pos = s.position();
                        if (validCoord(pos, xLog)) {
                            if (pos - 0.5 < xMin) xMin = pos - 0.5;
                            if (pos + 0.5 > xMax) xMax = pos + 0.5;
                        }
                        double lo = s.whiskerLow(), hi = s.whiskerHigh();
                        if (box.showOutliers()) {
                            for (double o : s.outliers()) {
                                if (o < lo) lo = o;
                                if (o > hi) hi = o;
                            }
                        }
                        if (validCoord(lo, targetLog)) {
                            if (secondary) { if (lo < y2Min) y2Min = lo; }
                            else { if (lo < yMin) yMin = lo; }
                        }
                        if (validCoord(hi, targetLog)) {
                            if (secondary) { if (hi > y2Max) y2Max = hi; }
                            else { if (hi > yMax) yMax = hi; }
                        }
                    }
                }
                case WaterfallTrace wf -> {
                    int n = wf.pointCount();
                    DoubleColumn xs = wf.x();
                    double halfStep = medianHalfStep(xs);
                    if (!targetLog && n > 0) {
                        if (secondary) { if (0.0 < y2Min) y2Min = 0.0; if (0.0 > y2Max) y2Max = 0.0; }
                        else { if (0.0 < yMin) yMin = 0.0; if (0.0 > yMax) yMax = 0.0; }
                    }
                    for (int i = 0; i < n; i++) {
                        double xv = xs.get(i);
                        if (validCoord(xv, xLog)) {
                            if (xv - halfStep < xMin) xMin = xv - halfStep;
                            if (xv + halfStep > xMax) xMax = xv + halfStep;
                        }
                        double lo = Math.min(wf.barStart(i), wf.barEnd(i));
                        double hi = Math.max(wf.barStart(i), wf.barEnd(i));
                        if (validCoord(lo, targetLog)) {
                            if (secondary) { if (lo < y2Min) y2Min = lo; }
                            else { if (lo < yMin) yMin = lo; }
                        }
                        if (validCoord(hi, targetLog)) {
                            if (secondary) { if (hi > y2Max) y2Max = hi; }
                            else { if (hi > yMax) yMax = hi; }
                        }
                    }
                }
                case ContourTrace ct -> {
                    DoubleColumn xs = ct.xCoords(), ys = ct.yCoords();
                    if (xs.finiteCount() > 0) {
                        if (xs.min() < xMin) xMin = xs.min();
                        if (xs.max() > xMax) xMax = xs.max();
                    }
                    if (ys.finiteCount() > 0) {
                        double lo = ys.min(), hi = ys.max();
                        if (secondary) {
                            if (lo < y2Min) y2Min = lo;
                            if (hi > y2Max) y2Max = hi;
                        } else {
                            if (lo < yMin) yMin = lo;
                            if (hi > yMax) yMax = hi;
                        }
                    }
                }
                case SweepTrace st -> {
                    var s = st.series();
                    double loX = s.fixedXMin();
                    double hiX = s.fixedXMax();
                    if (validCoord(loX, xLog) && loX < xMin) xMin = loX;
                    if (validCoord(hiX, xLog) && hiX > xMax) xMax = hiX;
                    @Nullable var hint = st.yRangeHint();
                    if (hint != null) {
                        if (secondary) {
                            if (hint.min() < y2Min) y2Min = hint.min();
                            if (hint.max() > y2Max) y2Max = hint.max();
                        } else {
                            if (hint.min() < yMin) yMin = hint.min();
                            if (hint.max() > yMax) yMax = hint.max();
                        }
                    } else {
                        for (int i = 0; i < s.capacity(); i++) {
                            if (!s.isSlotVisible(i)) continue;
                            double yv = s.yAtSlot(i);
                            if (validCoord(yv, targetLog)) {
                                if (secondary) {
                                    if (yv < y2Min) y2Min = yv;
                                    if (yv > y2Max) y2Max = yv;
                                } else {
                                    if (yv < yMin) yMin = yv;
                                    if (yv > yMax) yMax = yv;
                                }
                            }
                        }
                    }
                }
            }
        }

        if (hasBar && !yLog && Double.isFinite(yMin)) {
            yMin = Math.min(yMin, 0.0);
            yMax = Math.max(yMax, 0.0);
        }
        if (hasBarY2 && !y2Log && Double.isFinite(y2Min)) {
            y2Min = Math.min(y2Min, 0.0);
            y2Max = Math.max(y2Max, 0.0);
        }

        // Expand slightly to keep reference annotations visible when inside domain.
        for (var ann : annotations) {
            boolean secondary = ann.yAxis() == YAxisSlot.SECONDARY;
            switch (ann.kind()) {
                case HORIZONTAL_LINE, HORIZONTAL_BAND -> {
                    boolean targetLog = secondary ? y2Log : yLog;
                    boolean endValid = ann.kind() == ReferenceAnnotation.Kind.HORIZONTAL_LINE
                            || validCoord(ann.end(), targetLog);
                    if (validCoord(ann.start(), targetLog) && endValid) {
                        double lo = ann.kind() == ReferenceAnnotation.Kind.HORIZONTAL_BAND
                                ? Math.min(ann.start(), ann.end()) : ann.start();
                        double hi = ann.kind() == ReferenceAnnotation.Kind.HORIZONTAL_BAND
                                ? Math.max(ann.start(), ann.end()) : ann.start();
                        if (secondary) {
                            if (lo < y2Min) y2Min = lo;
                            if (hi > y2Max) y2Max = hi;
                        } else {
                            if (lo < yMin) yMin = lo;
                            if (hi > yMax) yMax = hi;
                        }
                    }
                }
                case VERTICAL_LINE, VERTICAL_BAND -> {
                    if (validCoord(ann.start(), xLog) && validCoord(ann.end(), xLog)) {
                        if (ann.start() < xMin) xMin = ann.start();
                        if (ann.end() > xMax) xMax = ann.end();
                    }
                }
            }
        }

        AxisRange rx;
        if (xAxis.fixedRange() != null) {
            rx = xAxis.fixedRange();
        } else if (xAxis.scale() instanceof CategoryScale cat) {
            rx = cat.fullRange();
        } else {
            rx = finalizeRange(xMin, xMax, xAxis.autoscalePadding(), xLog);
        }

        AxisRange ry = yAxis.fixedRange() != null
                ? yAxis.fixedRange()
                : finalizeRange(yMin, yMax, yAxis.autoscalePadding(), yLog);

        @Nullable AxisRange ry2 = null;
        if (y2Spec != null) {
            ry2 = y2Spec.fixedRange() != null
                    ? y2Spec.fixedRange()
                    : finalizeRange(y2Min, y2Max, y2Spec.autoscalePadding(), y2Log);
        }
        return new AutoRanges(rx, ry, ry2);
    }

    /// Checks whether a coordinate is valid for the target scale.
    private static boolean validCoord(double value, boolean isLog) {
        return Double.isFinite(value) && (!isLog || value > 0.0);
    }

    /// Computes half the median positive spacing between adjacent X coordinates.
    static double medianHalfStep(DoubleColumn xs) {
        int n = xs.size();
        if (n < 2) return 0.5;
        int sampleCap = Math.min(n - 1, 256);
        double[] diffs = new double[sampleCap];
        int k = 0;
        for (int i = 1; i < n && k < sampleCap; i++) {
            double d = Math.abs(xs.get(i) - xs.get(i - 1));
            if (Double.isFinite(d) && d > 1e-12) diffs[k++] = d;
        }
        if (k == 0) return 0.5;
        java.util.Arrays.sort(diffs, 0, k);
        return diffs[k / 2] * 0.5;
    }

    /// Applies padding and safeguards degenerate/logarithmic intervals.
    private static AxisRange finalizeRange(double min, double max, double padding, boolean isLog) {
        if (!Double.isFinite(min) || !Double.isFinite(max)) {
            return isLog ? new AxisRange(1.0, 100.0) : new AxisRange(0.0, 1.0);
        }
        if (isLog) {
            double lo = Math.max(1e-300, min);
            double hi = Math.max(lo * 1.1, max);
            double lnLo = Math.log(lo);
            double lnHi = Math.log(hi);
            double lnSpan = lnHi - lnLo;
            double pad = lnSpan * padding;
            double outLo = Math.exp(lnLo - pad);
            double outHi = Math.exp(lnHi + pad);
            return outLo > 0.0 && outHi > outLo && Double.isFinite(outLo) && Double.isFinite(outHi)
                    ? new AxisRange(outLo, outHi)
                    : new AxisRange(lo, hi);
        }
        return AxisRange.safe(min, max).padded(padding);
    }

    /// Mutable fluent builder producing immutable {@link CartesianPlotModel} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Starts with the default chart settings and no data.
        public Builder() {}

        /// Title string.
        private String title = "";
        /// Subtitle string.
        private String subtitle = "";
        /// X axis spec.
        private AxisSpec xAxis = AxisSpec.linear();
        /// Primary Y axis spec.
        private AxisSpec yAxis = AxisSpec.linear();
        /// Optional secondary Y axis spec.
        private @Nullable AxisSpec secondaryYAxis;
        /// Trace list.
        private final List<Trace> traces = new ArrayList<>();
        /// Annotation list.
        private final List<ReferenceAnnotation> annotations = new ArrayList<>();
        /// Bar arrangement mode.
        private BarMode barMode = BarMode.GROUP;
        /// Categorical palette.
        private ChartPalette palette = ChartPalette.OKABE_ITO;
        /// Legend placement.
        private LegendPosition legendPosition = LegendPosition.TOP;
        /// ModeBar enabled flag.
        private boolean showModeBar = true;
        /// Crosshair/tooltip enabled flag.
        private boolean showCrosshair = true;

        /// Sets the main plot title.
        public Builder title(String value) { this.title = Objects.requireNonNull(value); return this; }
        /// Sets the subtitle displayed beneath the title.
        public Builder subtitle(String value) { this.subtitle = Objects.requireNonNull(value); return this; }
        /// Configures the horizontal axis.
        public Builder xAxis(AxisSpec spec) { this.xAxis = Objects.requireNonNull(spec); return this; }
        /// Configures the primary left vertical axis.
        public Builder yAxis(AxisSpec spec) { this.yAxis = Objects.requireNonNull(spec); return this; }
        /// Configures an optional secondary right vertical axis.
        public Builder secondaryYAxis(@Nullable AxisSpec spec) { this.secondaryYAxis = spec; return this; }
        /// Appends a single trace.
        public Builder addTrace(Trace trace) { this.traces.add(Objects.requireNonNull(trace)); return this; }
        /// Appends multiple traces in order.
        public Builder addTraces(List<? extends Trace> list) {
            for (var t : list) addTrace(t);
            return this;
        }
        /// Appends a reference annotation.
        public Builder addAnnotation(ReferenceAnnotation annotation) {
            this.annotations.add(Objects.requireNonNull(annotation));
            return this;
        }
        /// Sets the multi-series bar layout mode.
        public Builder barMode(BarMode mode) { this.barMode = Objects.requireNonNull(mode); return this; }
        /// Sets the categorical fallback palette.
        public Builder palette(ChartPalette value) { this.palette = Objects.requireNonNull(value); return this; }
        /// Sets legend placement.
        public Builder legendPosition(LegendPosition position) { this.legendPosition = Objects.requireNonNull(position); return this; }
        /// Shows or hides the floating ModeBar.
        public Builder showModeBar(boolean show) { this.showModeBar = show; return this; }
        /// Enables or disables the unified hover crosshair and tooltip.
        public Builder showCrosshair(boolean show) { this.showCrosshair = show; return this; }

        /// Freezes this builder into an immutable {@link CartesianPlotModel}.
        public CartesianPlotModel build() {
            return new CartesianPlotModel(this);
        }
    }
}
