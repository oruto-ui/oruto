package org.glavo.oruto.charts.trace;

import org.jetbrains.annotations.NotNullByDefault;

/// Bar accumulation semantics for {@link WaterfallTrace} entries.
@NotNullByDefault
public enum WaterfallMeasure {
    /// Adds the value onto the running total, spanning {@code [prevTotal, prevTotal + value]}.
    RELATIVE,
    /// Draws a summary bar from {@code 0} to the current running total.
    TOTAL,
    /// Resets the running total to {@code value} and draws a bar from {@code 0} to {@code value}.
    ABSOLUTE
}
