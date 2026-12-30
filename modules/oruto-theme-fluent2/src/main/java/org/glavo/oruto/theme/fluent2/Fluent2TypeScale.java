package org.glavo.oruto.theme.fluent2;

import org.jetbrains.annotations.NotNullByDefault;

/// Authentic Microsoft Fluent 2 / WinUI 3 eight-step typography ramp.
@NotNullByDefault
public enum Fluent2TypeScale {
    /// Captions, secondary metadata, and helper text (`12 / 16`, weight `400`).
    CAPTION(12f, 16f, 400f),
    /// Standard body copy (`14 / 20`, weight `400`).
    BODY(14f, 20f, 400f),
    /// Emphasized body copy and list titles (`14 / 20`, weight `600`).
    BODY_STRONG(14f, 20f, 600f),
    /// Larger readable prose (`18 / 24`, weight `400`).
    BODY_LARGE(18f, 24f, 400f),
    /// Section and panel subtitles (`20 / 28`, weight `600`).
    SUBTITLE(20f, 28f, 600f),
    /// Page titles (`28 / 36`, weight `600`).
    TITLE(28f, 36f, 600f),
    /// Large hero titles (`40 / 52`, weight `600`).
    TITLE_LARGE(40f, 52f, 600f),
    /// Display headlines (`68 / 92`, weight `600`).
    DISPLAY(68f, 92f, 600f);

    /// Logical font size in dp before {@code Environment.TEXT_SCALE}.
    private final float fontSize;
    /// Target line height in dp before {@code Environment.TEXT_SCALE}.
    private final float lineHeight;
    /// CSS/OpenType font weight.
    private final float fontWeight;

    Fluent2TypeScale(float fontSize, float lineHeight, float fontWeight) {
        this.fontSize = fontSize;
        this.lineHeight = lineHeight;
        this.fontWeight = fontWeight;
    }

    /// Logical font size in dp.
    public float fontSize() {
        return fontSize;
    }

    /// Target line height in dp.
    public float lineHeight() {
        return lineHeight;
    }

    /// Ratio {@code lineHeight / fontSize} suitable for {@code StyleKey.LINE_HEIGHT}.
    public float lineHeightRatio() {
        return lineHeight / fontSize;
    }

    /// Font weight (`400` regular or `600` semibold).
    public float fontWeight() {
        return fontWeight;
    }
}
