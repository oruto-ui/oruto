package org.glavo.oruto.font;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Unscaled design metrics in font units with positive Y pointing up.
@SuppressWarnings("exports")
@NotNullByDefault
public record FontMetrics(int unitsPerEm, int ascent, int descent, int lineGap, int capHeight, int xHeight,
                          int underlinePosition, int underlineThickness, int strikeoutPosition,
                          int strikeoutSize, Rect boundingBox) {
    /// Thickness of the strikeout stroke in design units.
    public int strikeoutThickness() { return strikeoutSize; }

    /// Scales all distances to a finite positive size.
    public ScaledMetrics scale(float fontSize) {
        float k = factor(fontSize);
        return new ScaledMetrics(fontSize, ascent*k, descent*k, lineGap*k, capHeight*k, xHeight*k,
                underlinePosition*k, underlineThickness*k, strikeoutPosition*k, strikeoutSize*k,
                new Rect(boundingBox.x()*k, boundingBox.y()*k, boundingBox.width()*k, boundingBox.height()*k));
    }

    /// Returns the design-to-local conversion.
    float factor(float size) {
        if (!(size > 0) || !Float.isFinite(size)) throw new IllegalArgumentException("Invalid font size");
        return size / unitsPerEm;
    }
}
