package org.glavo.oruto.app.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.AppThemeMode;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.interaction.IndicationInstance;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Regression tests for reactive {@code Environment.INDICATION} propagation and theme-extension preservation.
@NotNullByDefault
final class AppContextThemeSyncTest {
    /// Custom design-system token extension carried across theme transitions.
    private record MarkerToken(String name) {}

    /// Minimal custom indication distinct from the default state-layer indication.
    private static final Indication CUSTOM_INDICATION = (_, _) -> IndicationInstance.NOOP;

    /// Creates a theme family carrying both a marker extension and a custom indication.
    private static Theme familyTheme(ThemeAppearance appearance) {
        Theme base = switch (appearance) {
            case LIGHT -> Themes.light();
            case DARK -> Themes.dark();
            case HIGH_CONTRAST -> Themes.highContrast();
        };
        return base.withExtension(MarkerToken.class, new MarkerToken("custom-" + appearance.name()))
                .withExtension(Indication.class, CUSTOM_INDICATION)
                .withAppearanceResolver(AppContextThemeSyncTest::familyTheme);
    }

    @Test
    void themeSwitchPropagatesIndicationAndPreservesExtensions() throws Exception {
        var config = AppLaunchConfig.builder("ThemeSyncTest", new Size(200, 120))
                .platform("headless")
                .backend("cpu")
                .build();

        OrutoApp.runHeadless(config, ctx -> BoxWidget.create().size(100, 60), ctx -> {
            // Switch runtime theme to a family carrying custom Indication and MarkerToken.
            ctx.theme().set(familyTheme(ThemeAppearance.LIGHT));
            assertSame(CUSTOM_INDICATION, ctx.windows().baseEnvironment().get(Environment.INDICATION));
            assertEquals(new MarkerToken("custom-LIGHT"), ctx.theme().peek().extension(MarkerToken.class));

            // Switch theme mode to DARK and verify extensions and indication remain intact.
            ctx.themeMode().set(AppThemeMode.DARK);
            assertEquals(ThemeAppearance.DARK, ctx.theme().peek().appearance());
            assertEquals(new MarkerToken("custom-DARK"), ctx.theme().peek().extension(MarkerToken.class));
            assertSame(CUSTOM_INDICATION, ctx.windows().baseEnvironment().get(Environment.INDICATION));

            // Switch back to a preset theme without custom Indication extension and verify INDICATION resets.
            ctx.theme().set(Themes.light());
            assertNotSame(CUSTOM_INDICATION, ctx.windows().baseEnvironment().get(Environment.INDICATION));
        });
    }
}
