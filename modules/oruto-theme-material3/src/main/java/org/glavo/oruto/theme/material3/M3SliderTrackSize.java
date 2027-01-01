package org.glavo.oruto.theme.material3;

import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 Expressive 5-tier slider track thickness presets.
@NotNullByDefault
public enum M3SliderTrackSize {
    /// Extra small track (`16dp` track, `44dp` handle, `8dp` outer corner radius).
    XS(16f, 44f, 8f, 0f),
    /// Small track (`24dp` track, `44dp` handle, `8dp` outer corner radius, `18dp` inset icon).
    S(24f, 44f, 8f, 18f),
    /// Medium track (`40dp` track, `52dp` handle, `12dp` outer corner radius, `20dp` inset icon).
    M(40f, 52f, 12f, 20f),
    /// Large track (`56dp` track, `68dp` handle, `16dp` outer corner radius, `24dp` inset icon).
    L(56f, 68f, 16f, 24f),
    /// Extra large track (`96dp` track, `108dp` handle, `16dp` outer corner radius, `24dp` inset icon).
    XL(96f, 108f, 16f, 24f);

    /// Track cross-axis thickness in logical dp.
    private final float thickness;
    /// Vertical pill handle height in logical dp.
    private final float handleHeight;
    /// Outer corner radius at track ends in logical dp.
    private final float outerCornerRadius;
    /// Inset icon edge size in logical dp, or `0f` when too narrow for an inset icon.
    private final float iconSize;

    /// Initializes one slider track thickness tier.
    M3SliderTrackSize(float thickness, float handleHeight, float outerCornerRadius, float iconSize) {
        this.thickness = thickness;
        this.handleHeight = handleHeight;
        this.outerCornerRadius = outerCornerRadius;
        this.iconSize = iconSize;
    }

    /// Returns the track cross-axis thickness in logical dp.
    public float thickness() {
        return thickness;
    }

    /// Returns the vertical pill handle height in logical dp.
    public float handleHeight() {
        return handleHeight;
    }

    /// Returns the outer corner radius applied to the track endpoints in logical dp.
    public float outerCornerRadius() {
        return outerCornerRadius;
    }

    /// Returns the inset icon edge size in logical dp, or `0f` when inset icons are omitted.
    public float iconSize() {
        return iconSize;
    }
}
