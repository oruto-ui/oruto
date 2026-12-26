package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.data.TimeColumn;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable financial OHLC / Candlestick trace backed by primitive {@link DoubleColumn}s.
@NotNullByDefault
public final class CandlestickTrace implements Trace {
    /// Monotonic fallback ID generator.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /// Stable trace identifier.
    private final String id;
    /// Display name.
    private final String name;
    /// X coordinate column (typically epoch ms or session index).
    private final DoubleColumn x;
    /// Opening prices.
    private final DoubleColumn open;
    /// Session high prices.
    private final DoubleColumn high;
    /// Session low prices.
    private final DoubleColumn low;
    /// Closing prices.
    private final DoubleColumn close;
    /// Visual style (candlestick vs OHLC ticks).
    private final CandlestickStyle style;
    /// Optional color for bullish ({@code close >= open}) bars; defaults to theme positive.
    private final @Nullable Color increasingColor;
    /// Optional color for bearish ({@code close < open}) bars; defaults to theme negative.
    private final @Nullable Color decreasingColor;
    /// When true, bullish candlesticks stroke an outline rather than filling solidly.
    private final boolean hollowIncreasing;
    /// Fraction of median bar spacing occupied by bodies.
    private final float bodyWidthFraction;
    /// Stroke width of high-low wicks and OHLC stems in logical pixels.
    private final float wickWidth;
    /// Target vertical axis slot.
    private final YAxisSlot yAxis;
    /// Initial visibility.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;
    /// Overall opacity in {@code [0, 1]}.
    private final float opacity;

    /// Constructs a frozen candlestick trace after validating matching column lengths.
    private CandlestickTrace(String id, String name, DoubleColumn x, DoubleColumn open, DoubleColumn high,
                             DoubleColumn low, DoubleColumn close, CandlestickStyle style,
                             @Nullable Color increasingColor, @Nullable Color decreasingColor,
                             boolean hollowIncreasing, float bodyWidthFraction, float wickWidth,
                             YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend, float opacity) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.x = Objects.requireNonNull(x, "x");
        this.open = Objects.requireNonNull(open, "open");
        this.high = Objects.requireNonNull(high, "high");
        this.low = Objects.requireNonNull(low, "low");
        this.close = Objects.requireNonNull(close, "close");
        int n = x.size();
        if (open.size() != n || high.size() != n || low.size() != n || close.size() != n) {
            throw new IllegalArgumentException("Candlestick columns must have identical lengths");
        }
        this.style = Objects.requireNonNull(style, "style");
        this.increasingColor = increasingColor;
        this.decreasingColor = decreasingColor;
        this.hollowIncreasing = hollowIncreasing;
        this.bodyWidthFraction = Math.clamp(bodyWidthFraction, 0.1f, 0.95f);
        this.wickWidth = Math.max(0.5f, wickWidth);
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);
    }

    /// Creates a candlestick trace over numeric X coordinates.
    public static CandlestickTrace of(String name, DoubleColumn x, DoubleColumn open, DoubleColumn high,
                                      DoubleColumn low, DoubleColumn close) {
        return new CandlestickTrace("candle-" + NEXT_ID.getAndIncrement(), name, x, open, high, low, close,
                CandlestickStyle.CANDLESTICK, null, null, false, 0.68f, 1.25f,
                YAxisSlot.PRIMARY, true, true, 1f);
    }

    /// Creates a candlestick trace over a {@link TimeColumn} axis.
    public static CandlestickTrace of(String name, TimeColumn x, DoubleColumn open, DoubleColumn high,
                                      DoubleColumn low, DoubleColumn close) {
        return of(name, x.asDoubleColumn(), open, high, low, close);
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return increasingColor; }
    @Override public YAxisSlot yAxis() { return yAxis; }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return opacity; }
    @Override public int pointCount() { return x.size(); }

    /// X coordinate column.
    public DoubleColumn x() { return x; }
    /// Opening price column.
    public DoubleColumn open() { return open; }
    /// High price column.
    public DoubleColumn high() { return high; }
    /// Low price column.
    public DoubleColumn low() { return low; }
    /// Closing price column.
    public DoubleColumn close() { return close; }
    /// Geometry style ({@link CandlestickStyle#CANDLESTICK} or {@link CandlestickStyle#OHLC}).
    public CandlestickStyle style() { return style; }
    /// Optional bullish bar color override.
    public @Nullable Color increasingColor() { return increasingColor; }
    /// Optional bearish bar color override.
    public @Nullable Color decreasingColor() { return decreasingColor; }
    /// Whether bullish candlestick bodies are drawn hollow.
    public boolean hollowIncreasing() { return hollowIncreasing; }
    /// Body width fraction relative to median spacing.
    public float bodyWidthFraction() { return bodyWidthFraction; }
    /// High-low wick stroke width in logical pixels.
    public float wickWidth() { return wickWidth; }

    /// Returns a copy with an explicit stable trace ID.
    public CandlestickTrace id(String value) {
        return new CandlestickTrace(value, name, x, open, high, low, close, style, increasingColor, decreasingColor,
                hollowIncreasing, bodyWidthFraction, wickWidth, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy using the requested visual style.
    public CandlestickTrace style(CandlestickStyle value) {
        return new CandlestickTrace(id, name, x, open, high, low, close, value, increasingColor, decreasingColor,
                hollowIncreasing, bodyWidthFraction, wickWidth, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy overriding the bullish bar color.
    public CandlestickTrace increasingColor(@Nullable Color value) {
        return new CandlestickTrace(id, name, x, open, high, low, close, style, value, decreasingColor,
                hollowIncreasing, bodyWidthFraction, wickWidth, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy overriding the bearish bar color.
    public CandlestickTrace decreasingColor(@Nullable Color value) {
        return new CandlestickTrace(id, name, x, open, high, low, close, style, increasingColor, value,
                hollowIncreasing, bodyWidthFraction, wickWidth, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy toggling hollow bullish candlestick bodies.
    public CandlestickTrace hollowIncreasing(boolean value) {
        return new CandlestickTrace(id, name, x, open, high, low, close, style, increasingColor, decreasingColor,
                value, bodyWidthFraction, wickWidth, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy adjusting body width fraction in {@code (0.1, 0.95]}.
    public CandlestickTrace bodyWidthFraction(float fraction) {
        return new CandlestickTrace(id, name, x, open, high, low, close, style, increasingColor, decreasingColor,
                hollowIncreasing, fraction, wickWidth, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy adjusting wick stroke width in logical pixels.
    public CandlestickTrace wickWidth(float px) {
        return new CandlestickTrace(id, name, x, open, high, low, close, style, increasingColor, decreasingColor,
                hollowIncreasing, bodyWidthFraction, px, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy binding to {@code slot}.
    public CandlestickTrace yAxis(YAxisSlot slot) {
        return new CandlestickTrace(id, name, x, open, high, low, close, style, increasingColor, decreasingColor,
                hollowIncreasing, bodyWidthFraction, wickWidth, slot, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy setting initial visibility.
    public CandlestickTrace visible(boolean value) {
        return new CandlestickTrace(id, name, x, open, high, low, close, style, increasingColor, decreasingColor,
                hollowIncreasing, bodyWidthFraction, wickWidth, yAxis, value, showInLegend, opacity);
    }

    /// Returns a copy controlling legend inclusion.
    public CandlestickTrace showInLegend(boolean value) {
        return new CandlestickTrace(id, name, x, open, high, low, close, style, increasingColor, decreasingColor,
                hollowIncreasing, bodyWidthFraction, wickWidth, yAxis, initiallyVisible, value, opacity);
    }

    /// Returns a copy setting opacity clamped to {@code [0, 1]}.
    public CandlestickTrace opacity(float value) {
        return new CandlestickTrace(id, name, x, open, high, low, close, style, increasingColor, decreasingColor,
                hollowIncreasing, bodyWidthFraction, wickWidth, yAxis, initiallyVisible, showInLegend, value);
    }
}
