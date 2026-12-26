package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;

/// UAX #29 grapheme cluster break class.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GraphemeBreakClass {
    /// Control.
    CONTROL,
    /// CR.
    CR,
    /// Extend.
    EXTEND,
    /// L.
    L,
    /// LF.
    LF,
    /// LV.
    LV,
    /// LVT.
    LVT,
    /// Prepend.
    PREPEND,
    /// Regional Indicator.
    REGIONAL_INDICATOR,
    /// SpacingMark.
    SPACING_MARK,
    /// T.
    T,
    /// V.
    V,
    /// Other.
    OTHER,
    /// ZWJ.
    ZWJ
}
