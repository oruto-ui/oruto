package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.theme.*;
import org.jetbrains.annotations.*;

/// Palette-relative colors for status content.
@SuppressWarnings("exports")
@NotNullByDefault
final class ToneColors {
    private ToneColors() {}

    static Color accentColor(Tone tone, ThemePalette p) {
        return switch (tone) {
            case NEUTRAL -> p.textSecondary();
            case ACCENT -> p.accent();
            case INFORMATIVE -> p.informative();
            case POSITIVE -> p.positive();
            case WARNING -> p.notice();
            case NEGATIVE -> p.negative();
        };
    }

    static Color onSolidColor(Tone tone, ThemePalette p) {
        return switch (tone) {
            case NEUTRAL -> p.surface();
            case ACCENT -> p.onAccent();
            case NEGATIVE -> p.onNegative();
            default -> {
                var c = accentColor(tone, p).toLinearSrgb();
                yield 0.2126 * c.c0() + 0.7152 * c.c1() + 0.0722 * c.c2() > 0.179 ? Color.BLACK : Color.WHITE;
            }
        };
    }

    static Color softFill(Tone tone, Theme theme) {
        var p = theme.palette();
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? p.surface()
                : p.surface().lerpOklab(accentColor(tone, p), 0.12f);
    }

    static Color softBorder(Tone tone, Theme theme) {
        var p = theme.palette();
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? accentColor(tone, p)
                : p.borderSubtle().lerpOklab(accentColor(tone, p), 0.32f);
    }

    static @Nullable StandardIcon defaultIcon(Tone tone) {
        return switch (tone) {
            case INFORMATIVE -> StandardIcon.INFO;
            case POSITIVE -> StandardIcon.SUCCESS;
            case WARNING -> StandardIcon.WARNING;
            case NEGATIVE -> StandardIcon.ERROR;
            default -> null;
        };
    }
}
