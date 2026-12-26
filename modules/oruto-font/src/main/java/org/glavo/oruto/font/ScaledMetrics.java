package org.glavo.oruto.font;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Font metrics scaled to local units, retaining the Y-up axis.
@SuppressWarnings("exports")
@NotNullByDefault
public record ScaledMetrics(float fontSize, float ascent, float descent, float lineGap, float capHeight,
                            float xHeight, float underlinePosition, float underlineThickness,
                            float strikeoutPosition, float strikeoutSize, Rect boundingBox) {
    /// Thickness of the strikeout stroke in local units.
    public float strikeoutThickness() { return strikeoutSize; }
}
