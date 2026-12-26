package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Relationship between stored color and opacity.
@SuppressWarnings("exports")
@NotNullByDefault
public enum AlphaMode {
    /// Ignore stored alpha and treat all pixels as opaque.
    OPAQUE,
    /// Color channels include the alpha factor.
    PREMULTIPLIED,
    /// Color channels are independent of alpha.
    STRAIGHT
}
