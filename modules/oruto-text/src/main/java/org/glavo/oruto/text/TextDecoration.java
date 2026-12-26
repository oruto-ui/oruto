package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Line positions share one pattern, color override and font-relative thickness multiplier.
@SuppressWarnings("exports")
@NotNullByDefault
public record TextDecoration(@Unmodifiable Set<TextDecorationLine> lines, TextDecorationStyle style,
                             @Nullable Color color, float thicknessScale, boolean skipInk) {
    /// Underlines avoid descenders by default.
    public TextDecoration(Set<TextDecorationLine> lines, TextDecorationStyle style, @Nullable Color color,
                          float thicknessScale) {
        this(lines, style, color, thicknessScale, true);
    }

    /// Controls interruption at glyph ink.
    public TextDecoration withSkipInk(boolean enabled) {
        return new TextDecoration(lines, style, color, thicknessScale, enabled);
    }

    /// No decoration.
    public static final TextDecoration NONE = new TextDecoration(Set.of(), TextDecorationStyle.SOLID, null, 1);
    /// A solid underline.
    public static final TextDecoration UNDERLINE = of(TextDecorationLine.UNDERLINE);
    /// A solid strike through the text.
    public static final TextDecoration STRIKETHROUGH = of(TextDecorationLine.STRIKETHROUGH);
    /// A solid overline.
    public static final TextDecoration OVERLINE = of(TextDecorationLine.OVERLINE);
    /// A wavy underline for annotations.
    public static final TextDecoration WAVY_UNDERLINE = UNDERLINE.withStyle(TextDecorationStyle.WAVY);

    /// Snapshots line choices and requires positive finite thickness.
    public TextDecoration {
        lines = Set.copyOf(lines);
        Objects.requireNonNull(style);
        if (!(thicknessScale > 0) || !Float.isFinite(thicknessScale))
            throw new IllegalArgumentException("Invalid decoration thickness scale");
    }

    /// Creates solid foreground-colored lines.
    public static TextDecoration of(TextDecorationLine... lines) {
        return new TextDecoration(Set.of(lines), TextDecorationStyle.SOLID, null, 1);
    }

    /// Changes the stroke pattern.
    public TextDecoration withStyle(TextDecorationStyle value) {
        return new TextDecoration(lines, value, color, thicknessScale, skipInk);
    }

    /// Overrides the foreground, or restores inheritance with null.
    public TextDecoration withColor(@Nullable Color value) {
        return new TextDecoration(lines, style, value, thicknessScale, skipInk);
    }

    /// Multiplies the font's stroke thickness.
    public TextDecoration withThicknessScale(float value) {
        return new TextDecoration(lines, style, color, value, skipInk);
    }
}
