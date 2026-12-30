package org.glavo.oruto.theme.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Checks standalone theme token contrast, sizing scales, and custom palette families without widgets.
@NotNullByDefault
final class ThemeTokensTest {
    /// Relative luminance in linear sRGB.
    private static double luminance(Color color) {
        var c = color.toLinearSRGB();
        return .2126 * c.c0() + .7152 * c.c1() + .0722 * c.c2();
    }

    /// Symmetric WCAG contrast ratio.
    private static void contrast(Color a, Color b, double minimum) {
        double x = luminance(a), y = luminance(b);
        double ratio = (Math.max(x, y) + .05) / (Math.min(x, y) + .05);
        assertTrue(ratio >= minimum, () -> a + " against " + b + " gives " + ratio);
    }

    /// Default foregrounds, button states, and interactive outlines satisfy contrast thresholds.
    @Test
    void contrast() {
        for (var t : List.of(Themes.light(), Themes.dark(), Themes.highContrast())) {
            var p = t.palette();
            double minimum = t == Themes.highContrast() ? 7 : 4.5;
            for (var bg : List.of(p.canvas(), p.surface(), p.surfaceElevated(), p.surfaceSubtle(),
                    p.surfaceHover(), p.surfaceActive(), p.selectionFill())) {
                contrast(p.textPrimary(), bg, minimum);
                contrast(p.textSecondary(), bg, minimum);
            }
            for (var bg : List.of(p.accent(), p.accentHover(), p.accentActive())) contrast(p.onAccent(), bg, minimum);
            for (var bg : List.of(p.negative(), p.negativeHover())) contrast(p.onNegative(), bg, minimum);
            for (var line : List.of(p.border(), p.borderStrong(), p.focusRing(), p.accent())) {
                contrast(line, p.surface(), 3);
                contrast(line, p.canvas(), 3);
            }
        }
    }

    /// Every density scale adjusts type size, padding, and control height consistently.
    @Test
    void scale() {
        var t = Themes.light();
        assertEquals(26, t.withDensity(Density.COMPACT).height(ControlSize.M));
        assertEquals(32, t.height(ControlSize.M));
        assertEquals(40, t.withDensity(Density.TOUCH).height(ControlSize.M));
        for (var size : ControlSize.values()) {
            assertTrue(t.withDensity(Density.COMPACT).fontSize(size) < t.fontSize(size));
            assertTrue(t.withDensity(Density.TOUCH).padding(size) > t.padding(size));
        }
        assertEquals(ThemeAppearance.HIGH_CONTRAST,
                Theme.from(Environment.empty().with(Environment.HIGH_CONTRAST, true)).appearance());
    }

    /// Host accessibility overrides and snapshot copies preserve custom palette families.
    @Test
    void customPaletteFamily() {
        var custom = Themes.light().withPaletteResolver(appearance -> switch (appearance) {
            case LIGHT -> Themes.dark().palette();
            case DARK -> Themes.highContrast().palette();
            case HIGH_CONTRAST -> Themes.light().palette();
        }).withDensity(Density.TOUCH).withPalette(Themes.dark().palette());
        var env = Environment.empty().with(Theme.KEY, Theme.dynamic(Signal.of(custom)))
                .with(Environment.HIGH_CONTRAST, true).with(Environment.REDUCED_MOTION, true);
        var forced = Theme.from(env);
        assertSame(forced, Theme.from(env));
        assertEquals(ThemeAppearance.HIGH_CONTRAST, forced.appearance());
        assertSame(Themes.light().palette(), forced.palette());
        var dark = forced.withAppearance(ThemeAppearance.DARK);
        assertSame(Themes.highContrast().palette(), dark.palette());
        assertSame(ThemeMotion.REDUCED, dark.motion());
        assertEquals(Density.TOUCH, dark.density());
        assertSame(custom.metrics(), dark.metrics());
        assertSame(Themes.light().palette(),
                dark.withPaletteResolver(null).withAppearance(ThemeAppearance.LIGHT).palette());
    }
}
