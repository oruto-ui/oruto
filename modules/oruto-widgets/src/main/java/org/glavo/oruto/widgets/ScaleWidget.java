package org.glavo.oruto.widgets;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.DoubleFunction;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// General-purpose linear and circular instrument scale with cached ticks, colored sections,
/// shaped labels, RTL horizontal mirroring, and reactive value indicators.
///
/// Live indicator signal changes invalidate only {@link DirtyDomain#PAINT} and reuse cached
/// track geometry and shaped tick labels without re-shaping text.
@NotNullByDefault
public final class ScaleWidget extends ThemedControl<ScaleWidget> {
    /// Default circular start angle in degrees (7:30 clock position).
    public static final float DEFAULT_START_DEGREES = 135f;
    /// Default circular sweep angle in degrees (270-degree clockwise gauge).
    public static final float DEFAULT_SWEEP_DEGREES = 270f;
    /// Default number formatter trimming trailing decimal zeros.
    private static final DoubleFunction<String> DEFAULT_FORMATTER = v ->
            BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();

    /// Scale orientation and tick placement mode.
    private ScaleMode mode = ScaleMode.HORIZONTAL_BOTTOM;
    /// Inclusive lower bound.
    private double min;
    /// Inclusive upper bound.
    private double max;
    /// Arc start angle in degrees for circular modes.
    private float startDegrees = DEFAULT_START_DEGREES;
    /// Arc sweep angle in degrees for circular modes (negative values sweep counter-clockwise).
    private float sweepDegrees = DEFAULT_SWEEP_DEGREES;
    /// Explicit major tick count when {@link #majorStep} is {@code Double.NaN}.
    private int majorTicks = 6;
    /// Optional explicit major tick step spacing, or {@code Double.NaN} to use {@link #majorTicks}.
    private double majorStep = Double.NaN;
    /// Number of minor ticks inserted between adjacent major ticks.
    private int minorTicksPerMajor = 4;
    /// Whether major tick labels are shaped and painted.
    private boolean showLabels = true;
    /// Formatter producing major tick label strings.
    private DoubleFunction<String> labelFormatter = DEFAULT_FORMATTER;
    /// Immutable list of colored/toned range sections.
    private @Unmodifiable List<ScaleSection> sections = List.of();
    /// Immutable list of reactive indicators.
    private @Unmodifiable List<ScaleIndicator> indicators = List.of();
    /// Base track thickness in logical dp.
    private float trackWidth = 4f;
    /// Preferred sizing tier.
    private ControlSize size = ControlSize.M;
    /// Optional cached static geometry matching {@link #cacheKey}.
    private @Nullable StaticCache cache;
    /// Cache key describing the exact inputs used to build {@link #cache}.
    private @Nullable CacheKey cacheKey;
    /// Diagnostic counter incremented whenever a tick label is shaped via {@link #shapeText}.
    private int labelShapeCount;

    /// Creates a scale covering {@code [min, max]} with default horizontal bottom ticks.
    private ScaleWidget(double min, double max) {
        super(new Behavior(), new Skin());
        validateRange(min, max);
        this.min = min;
        this.max = max;
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        focusable(false);
    }

    /// Creates a scale widget covering {@code [min, max]}.
    public static ScaleWidget of(double min, double max) {
        return new ScaleWidget(min, max);
    }

    /// Validates finite ordered bounds with non-zero finite span.
    private static void validateRange(double min, double max) {
        if (!(max > min) || !Double.isFinite(max - min)) {
            throw new IllegalArgumentException("Invalid scale range: [" + min + ", " + max + "]");
        }
    }

    /// Sets the scale orientation and tick placement mode.
    public ScaleWidget mode(ScaleMode value) {
        checkMutation();
        mode = Objects.requireNonNull(value, "value");
        invalidateStaticCache();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Updates the inclusive scale bounds {@code [min, max]}.
    public ScaleWidget range(double lower, double upper) {
        checkMutation();
        validateRange(lower, upper);
        min = lower;
        max = upper;
        invalidateStaticCache();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Configures circular arc start and sweep angles in degrees (for {@link ScaleMode#ROUND_INNER} and {@link ScaleMode#ROUND_OUTER}).
    public ScaleWidget angleRange(float startDeg, float sweepDeg) {
        checkMutation();
        if (!Float.isFinite(startDeg) || !Float.isFinite(sweepDeg)
                || sweepDeg == 0f || Math.abs(sweepDeg) > 360f) {
            throw new IllegalArgumentException("Invalid angle range: start=" + startDeg + ", sweep=" + sweepDeg);
        }
        startDegrees = startDeg;
        sweepDegrees = sweepDeg;
        invalidateStaticCache();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the total major tick count (at least {@code 2}) and clears any explicit {@link #majorStep(double)}.
    public ScaleWidget majorTicks(int count) {
        checkMutation();
        if (count < 2) throw new IllegalArgumentException("majorTicks must be >= 2: " + count);
        majorTicks = count;
        majorStep = Double.NaN;
        invalidateStaticCache();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an explicit major tick step spacing, overriding {@link #majorTicks(int)}.
    public ScaleWidget majorStep(double step) {
        checkMutation();
        if (!Double.isFinite(step) || step <= 0.0) {
            throw new IllegalArgumentException("majorStep must be finite and > 0: " + step);
        }
        majorStep = step;
        invalidateStaticCache();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the number of minor ticks rendered between adjacent major ticks.
    public ScaleWidget minorTicksPerMajor(int count) {
        checkMutation();
        if (count < 0) throw new IllegalArgumentException("minorTicksPerMajor must be >= 0: " + count);
        minorTicksPerMajor = count;
        invalidateStaticCache();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Shows or hides formatted major tick labels.
    public ScaleWidget showLabels(boolean show) {
        checkMutation();
        showLabels = show;
        invalidateStaticCache();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the formatter used to render major tick labels.
    public ScaleWidget labelFormatter(DoubleFunction<String> formatter) {
        checkMutation();
        labelFormatter = Objects.requireNonNull(formatter, "formatter");
        invalidateStaticCache();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Replaces the list of colored/toned alert sections.
    public ScaleWidget sections(List<ScaleSection> value) {
        checkMutation();
        sections = List.copyOf(Objects.requireNonNull(value, "value"));
        invalidateStaticCache();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Binds a single reactive needle indicator.
    public ScaleWidget indicator(ReadableDoubleSignal value) {
        return indicators(List.of(ScaleIndicator.needle(value)));
    }

    /// Replaces the list of reactive indicators.
    public ScaleWidget indicators(List<ScaleIndicator> value) {
        checkMutation();
        indicators = List.copyOf(Objects.requireNonNull(value, "value"));
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Sets the base track width in logical dp.
    public ScaleWidget trackWidth(float width) {
        checkMutation();
        if (!Float.isFinite(width) || width <= 0f) {
            throw new IllegalArgumentException("trackWidth must be finite and > 0: " + width);
        }
        trackWidth = width;
        invalidateStaticCache();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the preferred control size tier.
    public ScaleWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "value");
        invalidateStaticCache();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the active orientation mode.
    public ScaleMode mode() { return mode; }

    /// Returns the inclusive lower bound.
    public double min() { return min; }

    /// Returns the inclusive upper bound.
    public double max() { return max; }

    /// Returns the circular start angle in degrees.
    public float startDegrees() { return startDegrees; }

    /// Returns the circular sweep angle in degrees.
    public float sweepDegrees() { return sweepDegrees; }

    /// Returns the configured major tick count (or computed count when {@link #majorStep(double)} is set).
    public int majorTickCount() {
        return computeMajorValues().length;
    }

    /// Returns the configured minor tick count per major interval.
    public int minorTicksPerMajor() { return minorTicksPerMajor; }

    /// Returns whether major tick labels are enabled.
    public boolean showsLabels() { return showLabels; }

    /// Returns the immutable list of range sections.
    public @Unmodifiable List<ScaleSection> sections() { return sections; }

    /// Returns the immutable list of reactive indicators.
    public @Unmodifiable List<ScaleIndicator> indicators() { return indicators; }

    /// Returns the base track width in logical dp.
    public float trackWidth() { return trackWidth; }

    /// Returns the number of times tick labels have been shaped (verifies zero re-shaping on indicator updates).
    public int labelShapeCount() { return labelShapeCount; }

    /// Returns the computed major tick values along {@code [min, max]}.
    double[] computeMajorValues() {
        if (Double.isFinite(majorStep) && majorStep > 0.0) {
            var values = new ArrayList<Double>();
            double eps = majorStep * 1e-6;
            for (int k = 0; k < 256; k++) {
                double v = min + k * majorStep;
                if (v > max + eps) break;
                values.add(Math.min(v, max));
                if (Math.abs(v - max) <= eps) break;
            }
            if (values.size() < 2) {
                return new double[]{min, max};
            }
            double[] arr = new double[values.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = values.get(i);
            return arr;
        }
        int count = Math.max(2, majorTicks);
        double[] arr = new double[count];
        double span = max - min;
        for (int i = 0; i < count; i++) {
            arr[i] = min + (span * i) / (count - 1);
        }
        return arr;
    }

    /// Clears cached static geometry and shaped labels.
    private void invalidateStaticCache() {
        cache = null;
        cacheKey = null;
    }

    @Override
    protected void onMount() {
        super.onMount();
        double[] lastValues = new double[0];
        // Re-read indicator signals during paint-domain observation only (never invalidates static geometry).
        watchPaintChange(new java.util.function.BooleanSupplier() {
            private double[] previous = lastValues;

            @Override
            public boolean getAsBoolean() {
                var list = indicators;
                if (list.isEmpty()) {
                    previous = lastValues;
                    return false;
                }
                if (previous.length != list.size()) {
                    previous = new double[list.size()];
                    for (int i = 0; i < list.size(); i++) {
                        previous[i] = list.get(i).value().get();
                    }
                    return true;
                }
                boolean changed = false;
                for (int i = 0; i < list.size(); i++) {
                    double next = list.get(i).value().get();
                    if (Double.compare(next, previous[i]) != 0) {
                        previous[i] = next;
                        changed = true;
                    }
                }
                return changed;
            }
        });
    }

    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    @Override
    public @Nullable SemanticRole semanticRole() {
        return indicators.isEmpty() ? null : SemanticRole.PROGRESS_BAR;
    }

    @Override
    public @Nullable Double semanticValueMin() {
        return indicators.isEmpty() ? null : min;
    }

    @Override
    public @Nullable Double semanticValueMax() {
        return indicators.isEmpty() ? null : max;
    }

    @Override
    public @Nullable Double semanticValueNow() {
        if (indicators.isEmpty()) return null;
        return Math.clamp(indicators.getFirst().value().peek(), min, max);
    }

    /// Maps a normalized fraction {@code [0, 1]} to an angle in radians for this scale's arc range.
    double fractionToAngleRadians(double t) {
        return Math.toRadians(startDegrees + sweepDegrees * Math.clamp(t, 0.0, 1.0));
    }

    /// Maps a value in {@code [min, max]} to normalized fraction {@code [0, 1]}.
    double normalize(double value) {
        return Math.clamp((value - min) / (max - min), 0.0, 1.0);
    }

    /// Builds a two-point line segment path.
    public static Path linePath(float x1, float y1, float x2, float y2) {
        var b = Path.builder();
        b.moveTo(x1, y1);
        b.lineTo(x2, y2);
        return b.build();
    }

    /// Builds a closed triangle path from three vertices.
    private static Path trianglePath(float x1, float y1, float x2, float y2, float x3, float y3) {
        var b = Path.builder();
        b.moveTo(x1, y1);
        b.lineTo(x2, y2);
        b.lineTo(x3, y3);
        b.closePath();
        return b.build();
    }

    /// Builds a circular arc path at the given radius and center.
    public static Path buildArcPath(float cx, float cy, float radius, double startRad, double sweepRad) {
        int steps = Math.max(8, (int) Math.ceil(Math.abs(sweepRad) * 24.0 / Math.PI * 2.0));
        var path = Path.builder();
        path.moveTo(cx + (float) Math.cos(startRad) * radius, cy + (float) Math.sin(startRad) * radius);
        for (int i = 1; i <= steps; i++) {
            double theta = startRad + (sweepRad * i) / steps;
            path.lineTo(cx + (float) Math.cos(theta) * radius, cy + (float) Math.sin(theta) * radius);
        }
        return path.build();
    }

    /// Snaps a logical coordinate to the nearest physical pixel center for crisp 1px lines.
    private static float snapPixel(float value, float scale) {
        if (!(scale > 0f) || !Float.isFinite(scale)) return value;
        return Math.round(value * scale) / scale;
    }

    /// Resolves a section color from explicit color override or semantic tone.
    private Color resolveColor(@Nullable Color explicit, @Nullable Tone tone, Color fallback) {
        if (explicit != null) return explicit;
        if (tone != null) return SkinDrawing.tone(tone, theme().palette());
        return fallback;
    }

    /// Ensures {@link #cache} matches the current bounds, mode, ticks, sections, theme, and fonts.
    private StaticCache ensureCache(Rect box, float scale) {
        var env = environment();
        boolean rtl = isHorizontal(mode) && isRtlHorizontal();
        float fontSize = theme().fontSize(ControlSize.XS);
        @Nullable FontFallbackChain fonts = env.containsLocal(Environment.FONTS) ? env.get(Environment.FONTS) : null;
        long rev = env.containsLocal(Environment.FONT_MANAGER) ? env.get(Environment.FONT_MANAGER).revision() : 0L;
        Locale locale = env.get(Environment.LOCALE);
        var key = new CacheKey(
                box.x(), box.y(), box.width(), box.height(), scale, mode, min, max,
                startDegrees, sweepDegrees, majorTicks, majorStep, minorTicksPerMajor,
                showLabels, labelFormatter, sections, trackWidth, rtl,
                theme().appearance(), fontSize, fonts, rev, locale);
        if (cache != null && key.equals(cacheKey)) {
            return cache;
        }
        StaticCache built = buildCache(box, scale, rtl, fontSize);
        cache = built;
        cacheKey = key;
        return built;
    }

    /// Builds static vector geometry and shapes tick labels once per cache miss.
    private StaticCache buildCache(Rect box, float scale, boolean rtl, float fontSize) {
        double[] majors = computeMajorValues();
        var sectionItems = new ArrayList<CachedSection>(sections.size());
        var majorSegs = new ArrayList<Segment>(majors.length);
        var minorSegs = new ArrayList<Segment>(Math.max(0, (majors.length - 1) * minorTicksPerMajor));
        var labels = new ArrayList<CachedLabel>(showLabels ? majors.length : 0);

        if (isRound(mode)) {
            float radius = computeRoundRadius(box);
            float cx = box.centerX();
            float cy = box.centerY();
            double startRad = Math.toRadians(startDegrees);
            double sweepRad = Math.toRadians(sweepDegrees);
            Path baseTrack = buildArcPath(cx, cy, radius, startRad, sweepRad);

            for (var s : sections) {
                double t0 = normalize(s.start());
                double t1 = normalize(s.end());
                if (t1 <= t0) continue;
                double sStart = startRad + sweepRad * t0;
                double sSweep = sweepRad * (t1 - t0);
                sectionItems.add(new CachedSection(
                        buildArcPath(cx, cy, radius, sStart, sSweep),
                        Rect.EMPTY,
                        s.color(), s.tone(), trackWidth * s.trackWidthScale()));
            }

            float dir = mode == ScaleMode.ROUND_INNER ? -1f : 1f;
            float majorLen = 8f;
            float minorLen = 4.5f;
            float halfTrack = trackWidth * 0.5f;
            for (int i = 0; i < majors.length; i++) {
                double t = normalize(majors[i]);
                double theta = startRad + sweepRad * t;
                float cos = (float) Math.cos(theta);
                float sin = (float) Math.sin(theta);
                float r0 = radius + dir * halfTrack;
                float r1 = r0 + dir * majorLen;
                majorSegs.add(new Segment(cx + cos * r0, cy + sin * r0, cx + cos * r1, cy + sin * r1));
                if (showLabels) {
                    String text = labelFormatter.apply(majors[i]);
                    @Nullable TextLayoutResult shaped = shapeLabel(text, fontSize);
                    if (shaped != null) {
                        float lr = r1 + dir * 10f;
                        labels.add(new CachedLabel(shaped, cx + cos * lr, cy + sin * lr));
                    }
                }
                if (i < majors.length - 1 && minorTicksPerMajor > 0) {
                    double tNext = normalize(majors[i + 1]);
                    for (int m = 1; m <= minorTicksPerMajor; m++) {
                        double tm = t + (tNext - t) * m / (minorTicksPerMajor + 1);
                        double mTheta = startRad + sweepRad * tm;
                        float mc = (float) Math.cos(mTheta);
                        float ms = (float) Math.sin(mTheta);
                        float mr1 = r0 + dir * minorLen;
                        minorSegs.add(new Segment(cx + mc * r0, cy + ms * r0, cx + mc * mr1, cy + ms * mr1));
                    }
                }
            }
            return new StaticCache(baseTrack, Rect.EMPTY, cx, cy, radius, 0f, 0f, 0f, rtl,
                    List.copyOf(sectionItems), List.copyOf(majorSegs), List.copyOf(minorSegs), List.copyOf(labels));
        }

        // Linear horizontal or vertical scale.
        boolean horizontal = isHorizontal(mode);
        float pad = 16f;
        float majorLen = 9f;
        float minorLen = 5f;
        float trackStart;
        float trackSpan;
        float trackPos;
        float dir;
        Rect baseRect;
        if (horizontal) {
            trackStart = box.x() + Math.min(pad, box.width() * 0.2f);
            trackSpan = Math.max(1f, box.width() - 2f * Math.min(pad, box.width() * 0.2f));
            boolean top = mode == ScaleMode.HORIZONTAL_TOP;
            trackPos = snapPixel(top ? box.maxY() - trackWidth - 4f : box.y() + 4f, scale);
            dir = top ? -1f : 1f;
            baseRect = new Rect(trackStart, trackPos, trackSpan, trackWidth);
        } else {
            trackStart = box.y() + Math.min(pad, box.height() * 0.2f);
            trackSpan = Math.max(1f, box.height() - 2f * Math.min(pad, box.height() * 0.2f));
            boolean startSide = mode == ScaleMode.VERTICAL_START;
            trackPos = snapPixel(startSide ? box.maxX() - trackWidth - 4f : box.x() + 4f, scale);
            dir = startSide ? -1f : 1f;
            baseRect = new Rect(trackPos, trackStart, trackWidth, trackSpan);
        }

        for (var s : sections) {
            double t0 = normalize(s.start());
            double t1 = normalize(s.end());
            if (t1 <= t0) continue;
            float w = trackWidth * s.trackWidthScale();
            Rect rect;
            if (horizontal) {
                float p0 = linearPos(trackStart, trackSpan, t0, true, rtl);
                float p1 = linearPos(trackStart, trackSpan, t1, true, rtl);
                float lo = Math.min(p0, p1);
                float hi = Math.max(p0, p1);
                rect = new Rect(lo, trackPos + (trackWidth - w) * 0.5f, hi - lo, w);
            } else {
                float p0 = linearPos(trackStart, trackSpan, t0, false, false);
                float p1 = linearPos(trackStart, trackSpan, t1, false, false);
                float lo = Math.min(p0, p1);
                float hi = Math.max(p0, p1);
                rect = new Rect(trackPos + (trackWidth - w) * 0.5f, lo, w, hi - lo);
            }
            sectionItems.add(new CachedSection(null, rect, s.color(), s.tone(), w));
        }

        for (int i = 0; i < majors.length; i++) {
            double t = normalize(majors[i]);
            float coord = snapPixel(linearPos(trackStart, trackSpan, t, horizontal, rtl), scale);
            float baseEdge = dir < 0f ? trackPos : trackPos + trackWidth;
            float endEdge = baseEdge + dir * majorLen;
            if (horizontal) {
                majorSegs.add(new Segment(coord, baseEdge, coord, endEdge));
            } else {
                majorSegs.add(new Segment(baseEdge, coord, endEdge, coord));
            }
            if (showLabels) {
                String text = labelFormatter.apply(majors[i]);
                @Nullable TextLayoutResult shaped = shapeLabel(text, fontSize);
                if (shaped != null) {
                    if (horizontal) {
                        float ly = endEdge + dir * (shaped.extent().height() * 0.5f + 4f);
                        labels.add(new CachedLabel(shaped, coord, ly));
                    } else {
                        float lx = endEdge + dir * (shaped.extent().width() * 0.5f + 5f);
                        labels.add(new CachedLabel(shaped, lx, coord));
                    }
                }
            }
            if (i < majors.length - 1 && minorTicksPerMajor > 0) {
                double tNext = normalize(majors[i + 1]);
                for (int m = 1; m <= minorTicksPerMajor; m++) {
                    double tm = t + (tNext - t) * m / (minorTicksPerMajor + 1);
                    float mc = snapPixel(linearPos(trackStart, trackSpan, tm, horizontal, rtl), scale);
                    float mEnd = baseEdge + dir * minorLen;
                    if (horizontal) {
                        minorSegs.add(new Segment(mc, baseEdge, mc, mEnd));
                    } else {
                        minorSegs.add(new Segment(baseEdge, mc, mEnd, mc));
                    }
                }
            }
        }
        return new StaticCache(null, baseRect, box.centerX(), box.centerY(), 0f,
                trackStart, trackSpan, trackPos, rtl,
                List.copyOf(sectionItems), List.copyOf(majorSegs), List.copyOf(minorSegs), List.copyOf(labels));
    }

    /// Computes linear coordinate mapping with RTL mirroring on horizontal scales and bottom-to-top vertical range.
    private static float linearPos(float start, float span, double t, boolean horizontal, boolean rtl) {
        double f = horizontal ? (rtl ? 1.0 - t : t) : (1.0 - t);
        return start + (float) (f * span);
    }

    /// Shapes a single major tick label and increments {@link #labelShapeCount}.
    private @Nullable TextLayoutResult shapeLabel(String text, float fontSize) {
        if (text.isEmpty()) return null;
        labelShapeCount++;
        return shapeText(text, fontSize);
    }

    /// Computes circular scale arc radius leaving room for ticks and labels.
    private float computeRoundRadius(Rect box) {
        float halfMin = Math.min(box.width(), box.height()) * 0.5f;
        float margin = mode == ScaleMode.ROUND_OUTER
                ? (showLabels ? 26f : 14f)
                : Math.max(trackWidth * 0.5f + 4f, 6f);
        return Math.max(6f, halfMin - margin);
    }

    /// Returns whether {@code m} is a horizontal linear mode.
    private static boolean isHorizontal(ScaleMode m) {
        return m == ScaleMode.HORIZONTAL_TOP || m == ScaleMode.HORIZONTAL_BOTTOM;
    }

    /// Returns whether {@code m} is a circular mode.
    private static boolean isRound(ScaleMode m) {
        return m == ScaleMode.ROUND_INNER || m == ScaleMode.ROUND_OUTER;
    }

    /// Paints live reactive indicators without rebuilding cached static geometry.
    private void paintIndicators(Canvas canvas, StaticCache cached) {
        if (indicators.isEmpty()) return;
        var p = theme().palette();
        boolean disabled = isEffectivelyDisabled();
        Color fallback = disabled ? p.textDisabled() : p.accent();

        for (var indicator : indicators) {
            Color ink = disabled ? p.textDisabled() : resolveColor(indicator.color(), indicator.tone(), fallback);
            double t = normalize(indicator.value().peek());
            if (isRound(mode)) {
                paintRoundIndicator(canvas, cached, indicator, t, ink);
            } else {
                paintLinearIndicator(canvas, cached, indicator, t, ink);
            }
        }
    }

    /// Paints one indicator along a circular scale.
    private void paintRoundIndicator(Canvas canvas, StaticCache cached, ScaleIndicator ind, double t, Color ink) {
        double startRad = Math.toRadians(startDegrees);
        double sweepRad = Math.toRadians(sweepDegrees);
        double theta = startRad + sweepRad * t;
        float cos = (float) Math.cos(theta);
        float sin = (float) Math.sin(theta);
        float r = cached.radius;
        switch (ind.style()) {
            case RANGE_BAR -> {
                double t0 = normalize(ind.origin());
                double lo = Math.min(t0, t);
                double hi = Math.max(t0, t);
                if (hi > lo) {
                    Path arc = buildArcPath(cached.cx, cached.cy, r,
                            startRad + sweepRad * lo, sweepRad * (hi - lo));
                    canvas.strokePath(arc, Stroke.width(trackWidth * ind.size()).capRound(), Brush.solid(ink));
                }
            }
            case DOT -> canvas.fillCircle(cached.cx + cos * r, cached.cy + sin * r, ind.size(), Brush.solid(ink));
            case NEEDLE -> {
                float tipX = cached.cx + cos * Math.max(2f, r - 2f);
                float tipY = cached.cy + sin * Math.max(2f, r - 2f);
                canvas.strokePath(linePath(cached.cx, cached.cy, tipX, tipY),
                        Stroke.width(ind.size()).capRound(), Brush.solid(ink));
                canvas.fillCircle(cached.cx, cached.cy, Math.max(3f, ind.size() * 1.6f), Brush.solid(ink));
            }
            case TRIANGLE -> {
                float s = ind.size();
                float dir = mode == ScaleMode.ROUND_INNER ? -1f : 1f;
                float tipR = r + dir * (trackWidth * 0.5f + 1f);
                float baseR = tipR + dir * s;
                float tx = -sin;
                float ty = cos;
                var tri = trianglePath(
                        cached.cx + cos * tipR, cached.cy + sin * tipR,
                        cached.cx + cos * baseR + tx * s * 0.5f, cached.cy + sin * baseR + ty * s * 0.5f,
                        cached.cx + cos * baseR - tx * s * 0.5f, cached.cy + sin * baseR - ty * s * 0.5f);
                canvas.fillPath(tri, FillRule.NON_ZERO, Brush.solid(ink));
            }
        }
    }

    /// Paints one indicator along a linear horizontal or vertical scale.
    private void paintLinearIndicator(Canvas canvas, StaticCache cached, ScaleIndicator ind, double t, Color ink) {
        boolean horizontal = isHorizontal(mode);
        float coord = linearPos(cached.trackStart, cached.trackSpan, t, horizontal, cached.rtl);
        float dir = (mode == ScaleMode.HORIZONTAL_TOP || mode == ScaleMode.VERTICAL_START) ? -1f : 1f;
        switch (ind.style()) {
            case RANGE_BAR -> {
                double t0 = normalize(ind.origin());
                float c0 = linearPos(cached.trackStart, cached.trackSpan, t0, horizontal, cached.rtl);
                float lo = Math.min(c0, coord);
                float hi = Math.max(c0, coord);
                if (hi > lo) {
                    float w = trackWidth * ind.size();
                    Rect bar = horizontal
                            ? new Rect(lo, cached.trackPos + (trackWidth - w) * 0.5f, hi - lo, w)
                            : new Rect(cached.trackPos + (trackWidth - w) * 0.5f, lo, w, hi - lo);
                    canvas.fillRoundedRect(SkinDrawing.rounded(bar, w * 0.5f), Brush.solid(ink));
                }
            }
            case DOT -> {
                float cx = horizontal ? coord : cached.trackPos + trackWidth * 0.5f;
                float cy = horizontal ? cached.trackPos + trackWidth * 0.5f : coord;
                canvas.fillCircle(cx, cy, ind.size(), Brush.solid(ink));
            }
            case NEEDLE -> {
                float base = dir < 0f ? cached.trackPos : cached.trackPos + trackWidth;
                float tip = base + dir * (12f + ind.size());
                Path needle = horizontal
                        ? linePath(coord, base, coord, tip)
                        : linePath(base, coord, tip, coord);
                canvas.strokePath(needle, Stroke.width(ind.size()).capRound(), Brush.solid(ink));
            }
            case TRIANGLE -> {
                float s = ind.size();
                float edge = dir < 0f ? cached.trackPos : cached.trackPos + trackWidth;
                float outer = edge + dir * s;
                Path tri = horizontal
                        ? trianglePath(coord, edge, coord - s * 0.5f, outer, coord + s * 0.5f, outer)
                        : trianglePath(edge, coord, outer, coord - s * 0.5f, outer, coord + s * 0.5f);
                canvas.fillPath(tri, FillRule.NON_ZERO, Brush.solid(ink));
            }
        }
    }

    /// Passive control behavior for non-interactive scales.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<ScaleWidget> {}

    /// Cached line segment in local logical coordinates.
    @NotNullByDefault
    private record Segment(float x1, float y1, float x2, float y2) {}

    /// Cached colored/toned section geometry.
    @NotNullByDefault
    private record CachedSection(@Nullable Path arcPath, Rect linearRect,
                                 @Nullable Color color, @Nullable Tone tone, float width) {}

    /// Cached shaped label with its centered anchor coordinate.
    @NotNullByDefault
    private record CachedLabel(TextLayoutResult layout, float cx, float cy) {}

    /// Immutable key governing {@link StaticCache} invalidation (excludes indicator values).
    @NotNullByDefault
    private record CacheKey(float x, float y, float width, float height, float scale, ScaleMode mode,
                            double min, double max, float startDegrees, float sweepDegrees,
                            int majorTicks, double majorStep, int minorTicksPerMajor,
                            boolean showLabels, DoubleFunction<String> formatter,
                            @Unmodifiable List<ScaleSection> sections, float trackWidth,
                            boolean rtl, ThemeAppearance appearance, float fontSize,
                            @Nullable FontFallbackChain fonts, long fontRevision, Locale locale) {}

    /// Precomputed static vector paths, tick segments, and shaped labels reused across indicator updates.
    @NotNullByDefault
    private record StaticCache(@Nullable Path roundTrack, Rect linearTrack,
                               float cx, float cy, float radius,
                               float trackStart, float trackSpan, float trackPos, boolean rtl,
                               @Unmodifiable List<CachedSection> sections,
                               @Unmodifiable List<Segment> majorTicks,
                               @Unmodifiable List<Segment> minorTicks,
                               @Unmodifiable List<CachedLabel> labels) {}

    /// Default / Spectrum 2 vector scale skin.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ScaleWidget> {
        @Override
        public LayoutMetrics measure(ScaleWidget c, LayoutContext cx, BoxConstraints limits) {
            Size preferred = switch (c.mode) {
                case ROUND_INNER, ROUND_OUTER -> {
                    float d = switch (c.size) {
                        case XS -> 72f;
                        case S -> 96f;
                        case M -> 132f;
                        case L -> 168f;
                        case XL -> 212f;
                    };
                    yield new Size(d, d);
                }
                case HORIZONTAL_TOP, HORIZONTAL_BOTTOM -> new Size(220f, c.showLabels ? 40f : 22f);
                case VERTICAL_START, VERTICAL_END -> new Size(c.showLabels ? 52f : 24f, 180f);
            };
            Size resolved = limits.constrain(preferred);
            return LayoutMetrics.of(resolved.width(), resolved.height());
        }

        @Override
        public void paint(ScaleWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean hc = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
            boolean disabled = c.isEffectivelyDisabled();
            Color trackColor = hc ? p.border() : p.surfaceActive();
            Color majorTickColor = disabled ? p.textDisabled() : p.textPrimary();
            Color minorTickColor = disabled ? p.textDisabled() : p.borderStrong();
            Color labelColor = disabled ? p.textDisabled() : p.textSecondary();

            StaticCache cached = c.ensureCache(box, scale);

            // Base track.
            if (cached.roundTrack != null) {
                canvas.strokePath(cached.roundTrack, Stroke.width(c.trackWidth).capRound(), Brush.solid(trackColor));
            } else if (!cached.linearTrack.isEmpty()) {
                canvas.fillRoundedRect(SkinDrawing.rounded(cached.linearTrack, c.trackWidth * 0.5f),
                        Brush.solid(trackColor));
            }

            // Alert / warning sections.
            for (var s : cached.sections) {
                Color color = disabled ? p.textDisabled() : c.resolveColor(s.color, s.tone, p.accent());
                if (s.arcPath != null) {
                    canvas.strokePath(s.arcPath, Stroke.width(s.width).capButt(), Brush.solid(color));
                } else if (!s.linearRect.isEmpty()) {
                    canvas.fillRect(s.linearRect, Brush.solid(color));
                }
            }

            // Minor and major tick marks.
            var minorBrush = Brush.solid(minorTickColor);
            float minorWidth = Math.max(1f, 1f / Math.max(1f, scale));
            for (var seg : cached.minorTicks) {
                canvas.strokePath(linePath(seg.x1, seg.y1, seg.x2, seg.y2), Stroke.width(minorWidth), minorBrush);
            }
            var majorBrush = Brush.solid(majorTickColor);
            for (var seg : cached.majorTicks) {
                canvas.strokePath(linePath(seg.x1, seg.y1, seg.x2, seg.y2), Stroke.width(1.5f).capRound(), majorBrush);
            }

            // Cached shaped labels.
            var labelBrush = Brush.solid(labelColor);
            for (var lbl : cached.labels) {
                float x = lbl.cx - lbl.layout.extent().width() * 0.5f;
                float y = lbl.cy - lbl.layout.extent().height() * 0.5f;
                canvas.drawGlyphRuns(lbl.layout.glyphRuns(), x, y, labelBrush);
            }

            // Reactive indicator overlays.
            c.paintIndicators(canvas, cached);
        }
    }
}
