package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Official Material Design 3 Expressive size tiers for {@link M3SplitButton}.
@NotNullByDefault
public enum M3SplitButtonSize {
    /// Extra-small (`32dp` height, `12dp` outer padding, `4dp` inner radius, `18dp` icon).
    EXTRA_SMALL(32f, 12f, 4f, 18f, 14f),
    /// Small (`36dp` height, `12dp` outer padding, `4dp` inner radius, `18dp` icon).
    SMALL(36f, 12f, 4f, 18f, 14f),
    /// Medium (`40dp` height, `16dp` outer padding, `4dp` inner radius, `20dp` icon).
    MEDIUM(40f, 16f, 4f, 20f, 14f),
    /// Large (`56dp` height, `24dp` outer padding, `8dp` inner radius, `24dp` icon).
    LARGE(56f, 24f, 8f, 24f, 16f),
    /// Extra-large (`96dp` height, `48dp` outer padding, `12dp` inner radius, `32dp` icon).
    EXTRA_LARGE(96f, 48f, 12f, 32f, 24f);

    /// Total control height in logical dp.
    final float height;
    /// Leading/trailing outer horizontal padding in logical dp.
    final float outerPadding;
    /// Facing inner corner radius between the primary and menu segments in logical dp.
    final float innerRadius;
    /// Icon glyph size in logical dp.
    final float iconSize;
    /// Label font size in logical dp.
    final float fontSize;

    M3SplitButtonSize(float height, float outerPadding, float innerRadius, float iconSize, float fontSize) {
        this.height = height;
        this.outerPadding = outerPadding;
        this.innerRadius = innerRadius;
        this.iconSize = iconSize;
        this.fontSize = fontSize;
    }

    /// Returns the total control height in logical dp.
    public float height() { return height; }

    /// Returns the inner facing corner radius in logical dp.
    public float innerRadius() { return innerRadius; }
}
