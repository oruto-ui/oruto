package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.widgets.theme.Density;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.glavo.oruto.widgets.theme.ThemeMotion;
import org.glavo.oruto.widgets.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies immutable Theme extensions, dynamic signal switching, and appearance resolvers.
@NotNullByDefault
final class ThemeExtensionsTest {
    /// Sample design-system extension bundle.
    @NotNullByDefault
    private record TokenBundle(String label, double contrast) {}

    /// Extensions remain immutable across derived themes and missing lookups return null.
    @Test
    void attachesAndPreservesExtensions() {
        var base = Themes.light();
        assertNull(base.extension(TokenBundle.class));
        var bundle = new TokenBundle("light", 0.0);
        var extended = base.withExtension(TokenBundle.class, bundle);
        assertNull(base.extension(TokenBundle.class));
        assertSame(bundle, extended.extension(TokenBundle.class));
        assertSame(bundle, extended.withDensity(Density.COMPACT).extension(TokenBundle.class));
        assertSame(bundle, extended.withPalette(Themes.dark().palette()).extension(TokenBundle.class));
        assertSame(bundle, extended.withSkins(base.skins()).extension(TokenBundle.class));
        assertSame(bundle, extended.withAppearance(ThemeAppearance.DARK).extension(TokenBundle.class));
    }

    /// Theme.dynamic tracks extension additions and removals across live swaps.
    @Test
    void dynamicThemeTracksExtensions() {
        var lightBundle = new TokenBundle("light", 0.0);
        var darkBundle = new TokenBundle("dark", 0.5);
        var source = Signal.of(Themes.light().withExtension(TokenBundle.class, lightBundle));
        var env = Theme.dynamic(source).environment();

        assertSame(lightBundle, Theme.from(env).extension(TokenBundle.class));

        source.set(Themes.dark());
        assertNull(Theme.from(env).extension(TokenBundle.class));

        source.set(Themes.dark().withExtension(TokenBundle.class, darkBundle));
        assertSame(darkBundle, Theme.from(env).extension(TokenBundle.class));
    }

    /// High-contrast resolution invokes the appearance resolver and reduced-motion keeps extensions.
    @Test
    void resolvesHighContrastAndReducedMotionWithExtensions() {
        var theme = family(ThemeAppearance.LIGHT).withDensity(Density.TOUCH);
        var baseEnv = theme.environment();
        @Nullable var light = Theme.from(baseEnv).extension(TokenBundle.class);
        assertEquals(new TokenBundle("LIGHT", 0.0), light);

        var hcEnv = baseEnv.with(Environment.HIGH_CONTRAST, true);
        var hcTheme = Theme.from(hcEnv);
        assertEquals(ThemeAppearance.HIGH_CONTRAST, hcTheme.appearance());
        assertEquals(Density.TOUCH, hcTheme.density());
        assertEquals(new TokenBundle("HIGH_CONTRAST", 1.0), hcTheme.extension(TokenBundle.class));

        var reducedEnv = hcEnv.with(Environment.REDUCED_MOTION, true);
        var reducedTheme = Theme.from(reducedEnv);
        assertEquals(ThemeMotion.REDUCED, reducedTheme.motion());
        assertEquals(ThemeAppearance.HIGH_CONTRAST, reducedTheme.appearance());
        assertEquals(new TokenBundle("HIGH_CONTRAST", 1.0), reducedTheme.extension(TokenBundle.class));
    }

    /// Builds a theme family whose appearance resolver recomputes both palette and extension.
    private static Theme family(ThemeAppearance appearance) {
        Theme base = switch (appearance) {
            case LIGHT -> Themes.light();
            case DARK -> Themes.dark();
            case HIGH_CONTRAST -> Themes.highContrast();
        };
        double contrast = appearance == ThemeAppearance.HIGH_CONTRAST ? 1.0 : 0.0;
        return base.withExtension(TokenBundle.class, new TokenBundle(appearance.name(), contrast))
                .withAppearanceResolver(ThemeExtensionsTest::family);
    }
}
