package org.glavo.oruto.charts.trace;

import org.jetbrains.annotations.NotNullByDefault;

/// Rendering geometry style for financial {@link CandlestickTrace} series.
@NotNullByDefault
public enum CandlestickStyle {
    /// Filled (or hollow) open-close body rectangles centered on high-low wicks.
    CANDLESTICK,
    /// Classic vertical high-low stem with left open tick and right close tick.
    OHLC
}
