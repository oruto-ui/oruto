package org.glavo.oruto.svg;

import org.jetbrains.annotations.NotNullByDefault;

/// Viewport fitting policy used when rendering an {@link SvgDocument} into a destination rectangle.
@SuppressWarnings("exports")
@NotNullByDefault
public enum SvgAspectFit {
    /// Honors the document's own `preserveAspectRatio` attribute (`xMidYMid meet` by default).
    SVG_DEFAULT,
    /// Uniformly scales to fit entirely inside the destination rectangle, preserving aspect ratio.
    CONTAIN,
    /// Uniformly scales to cover the entire destination rectangle, clipping overflow.
    COVER,
    /// Non-uniformly scales to fill the destination rectangle exactly.
    FILL,
    /// Draws at unscaled `viewBox` dimensions anchored at the destination origin.
    NONE
}
