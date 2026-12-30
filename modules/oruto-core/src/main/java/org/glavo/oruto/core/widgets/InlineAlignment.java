package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Vertical alignment policy (block-axis in vertical writing modes) for an inline widget inside {@link TextFlowWidget}.
@NotNullByDefault
public enum InlineAlignment {
    /// Aligns the widget's alphabetic baseline (or central baseline when vertical) with the text line baseline.
    BASELINE,
    /// Vertically centers the widget relative to the optical middle of the text line.
    CENTER,
    /// Aligns the widget's top edge with the text line ascent edge.
    TOP,
    /// Aligns the widget's bottom edge with the text line descent edge.
    BOTTOM
}
