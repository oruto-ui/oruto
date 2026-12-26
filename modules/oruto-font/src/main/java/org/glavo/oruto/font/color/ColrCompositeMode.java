package org.glavo.oruto.font.color;

import org.jetbrains.annotations.NotNullByDefault;

/// PaintComposite operators in OpenType order.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ColrCompositeMode {
    CLEAR, SRC, DEST, SRC_OVER, DEST_OVER, SRC_IN, DEST_IN, SRC_OUT, DEST_OUT, SRC_ATOP, DEST_ATOP,
    XOR, PLUS, SCREEN, OVERLAY, DARKEN, LIGHTEN, COLOR_DODGE, COLOR_BURN, HARD_LIGHT, SOFT_LIGHT,
    DIFFERENCE, EXCLUSION, MULTIPLY, HSL_HUE, HSL_SATURATION, HSL_COLOR, HSL_LUMINOSITY
}
