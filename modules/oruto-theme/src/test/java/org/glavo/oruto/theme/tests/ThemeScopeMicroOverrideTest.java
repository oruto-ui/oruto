package org.glavo.oruto.theme.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ControlSkinFactory;
import org.glavo.oruto.theme.StateLayerIndication;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeMetrics;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.theme.ThemeScope;
import org.glavo.oruto.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies ThemeScope.palette, ThemeScope.metrics, and ThemeScope.skin micro-overrides preserve
/// parent theme extensions and adapt cleanly across dynamic light/dark switches.
@NotNullByDefault
final class ThemeScopeMicroOverrideTest {
    /// Sample design-system extension record simulating tokens such as Material3Tokens.
    private record CustomTokens(String family, ThemeAppearance appearance) {}

    /// Minimal custom button skin used to verify exact-type scoped skin overrides.
    @NotNullByDefault
    private static final class MarkerButtonSkin implements ControlSkin<Button> {
        /// Counts installations triggered inside the scoped subtree.
        static int installCount;

        @Override
        public void install(Button control) {
            installCount++;
        }

        @Override
        public LayoutMetrics measure(Button control, LayoutContext cx, BoxConstraints constraints) {
            return LayoutMetrics.of(48, 24);
        }

        @Override
        public void paint(Button control, Canvas canvas, Rect bounds, float scale) {}
    }

    /// Builds a theme family carrying both an Indication and custom token extension per appearance.
    private static Theme buildFamilyTheme(ThemeAppearance initial) {
        return familySnapshot(initial);
    }

    /// Creates one appearance snapshot with an appearance-aware resolver.
    private static Theme familySnapshot(ThemeAppearance appearance) {
        Theme base = switch (appearance) {
            case LIGHT -> Themes.light();
            case DARK -> Themes.dark();
            case HIGH_CONTRAST -> Themes.highContrast();
        };
        return base
                .withExtension(Indication.class, StateLayerIndication.INSTANCE)
                .withExtension(CustomTokens.class, new CustomTokens("demo-m3", appearance))
                .withAppearanceResolver(ThemeScopeMicroOverrideTest::familySnapshot);
    }

    /// Replaces only the accent color in a palette snapshot.
    private static ThemePalette withAccent(ThemePalette palette, Color accent) {
        return new ThemePalette(
                palette.canvas(), palette.surface(), palette.surfaceElevated(), palette.surfaceSubtle(),
                palette.surfaceHover(), palette.surfaceActive(), palette.overlayScrim(), palette.borderSubtle(),
                palette.border(), palette.borderStrong(), palette.textPrimary(), palette.textSecondary(),
                palette.textDisabled(), accent, palette.accentHover(), palette.accentActive(),
                palette.onAccent(), palette.informative(), palette.positive(), palette.notice(),
                palette.negative(), palette.negativeHover(), palette.onNegative(), palette.focusRing(),
                palette.selectionFill());
    }

    /// Replaces only radiusMd in a metrics snapshot.
    private static ThemeMetrics withRadiusMd(ThemeMetrics m, float radiusMd) {
        return new ThemeMetrics(m.spacing(), m.radiusSm(), radiusMd, m.radiusLg(), m.radiusFull(),
                m.hairline(), m.stroke(), m.focusRingWidth(), m.focusRingOffset(),
                m.elevationSm(), m.elevationMd(), m.elevationLg(),
                m.fontSm(), m.fontMd(), m.fontLg(), m.fontXl(),
                m.fieldRadius(), m.popoverRadius(), m.alertShadow(), m.framedFields());
    }

    /// Verifies Theme.withPalette, Theme.withMetrics, and Theme.withSkin preserve extensions across appearance switches.
    @Test
    void themeWithMethodsPreserveExtensionsAcrossAppearanceSwitches() {
        var customAccent = Color.srgb8(0xD9, 0x46, 0xEF, 0xFF);
        var light = buildFamilyTheme(ThemeAppearance.LIGHT);
        var paletteTweaked = light.withPalette(withAccent(light.palette(), customAccent));
        assertEquals(customAccent, paletteTweaked.palette().accent());
        assertSame(StateLayerIndication.INSTANCE, paletteTweaked.extension(Indication.class));
        assertEquals(new CustomTokens("demo-m3", ThemeAppearance.LIGHT), paletteTweaked.extension(CustomTokens.class));

        var customMetrics = withRadiusMd(light.metrics(), 22f);
        var metricsTweaked = light.withMetrics(customMetrics);
        assertEquals(22f, metricsTweaked.metrics().radiusMd());
        assertSame(StateLayerIndication.INSTANCE, metricsTweaked.extension(Indication.class));
        var metricsDark = metricsTweaked.withAppearance(ThemeAppearance.DARK);
        assertEquals(ThemeAppearance.DARK, metricsDark.appearance());
        assertEquals(22f, metricsDark.metrics().radiusMd());
        assertEquals(new CustomTokens("demo-m3", ThemeAppearance.DARK), metricsDark.extension(CustomTokens.class));

        ControlSkinFactory<Button> factory = MarkerButtonSkin::new;
        var skinTweaked = light.withSkin(Button.class, factory);
        assertSame(StateLayerIndication.INSTANCE, skinTweaked.extension(Indication.class));
        var skinDark = skinTweaked.withAppearance(ThemeAppearance.DARK);
        assertEquals(ThemeAppearance.DARK, skinDark.appearance());
        assertEquals(new CustomTokens("demo-m3", ThemeAppearance.DARK), skinDark.extension(CustomTokens.class));
        assertSame(skinTweaked.skins(), skinDark.skins());
    }

    /// Verifies ThemeScope.palette, ThemeScope.metrics, and ThemeScope.skin isolate descendants while tracking
    /// live dynamic light/dark theme switches.
    @Test
    void themeScopeMicroOverridesIsolateSubtreesAndTrackDynamicSwitches() {
        MarkerButtonSkin.installCount = 0;
        var customAccent = Color.srgb8(0x10, 0xB9, 0x81, 0xFF);
        var themeSignal = Signal.of(buildFamilyTheme(ThemeAppearance.LIGHT));

        var outerButton = Button.of("Outer");
        var paletteButton = Button.of("Palette");
        var metricsButton = Button.of("Metrics");
        var skinButton = Button.of("Skin");

        var root = ColumnWidget.create().children(
                outerButton,
                ThemeScope.palette(p -> withAccent(p, customAccent), () -> paletteButton).materialize(),
                ThemeScope.metrics(m -> withRadiusMd(m, 18f), () -> metricsButton).materialize(),
                ThemeScope.skin(Button.class, MarkerButtonSkin::new, () -> skinButton).materialize());

        try (var ui = new UIRuntime()) {
            ui.mount(root, Theme.dynamic(themeSignal).environment());
            ui.commitFrame(0);

            var outerTheme = Theme.from(outerButton.environment());
            var paletteTheme = Theme.from(paletteButton.environment());
            var metricsTheme = Theme.from(metricsButton.environment());
            var skinTheme = Theme.from(skinButton.environment());

            // Subtree isolation in LIGHT mode.
            assertNotEquals(customAccent, outerTheme.palette().accent());
            assertEquals(customAccent, paletteTheme.palette().accent());
            assertEquals(18f, metricsTheme.metrics().radiusMd());
            assertNotEquals(18f, outerTheme.metrics().radiusMd());
            assertEquals(1, MarkerButtonSkin.installCount);

            // Extensions preserved everywhere.
            for (var t : new Theme[]{paletteTheme, metricsTheme, skinTheme}) {
                assertSame(StateLayerIndication.INSTANCE, t.extension(Indication.class));
                assertEquals(new CustomTokens("demo-m3", ThemeAppearance.LIGHT), t.extension(CustomTokens.class));
            }

            // Switch parent theme dynamically from LIGHT -> DARK.
            ui.runEventBatch(() -> themeSignal.set(buildFamilyTheme(ThemeAppearance.DARK)));
            ui.commitFrame(1);

            var outerDark = Theme.from(outerButton.environment());
            var paletteDark = Theme.from(paletteButton.environment());
            var metricsDark = Theme.from(metricsButton.environment());
            var skinDark = Theme.from(skinButton.environment());

            assertEquals(ThemeAppearance.DARK, outerDark.appearance());
            assertEquals(ThemeAppearance.DARK, paletteDark.appearance());
            assertEquals(customAccent, paletteDark.palette().accent());
            assertEquals(outerDark.palette().canvas(), paletteDark.palette().canvas());
            assertEquals(ThemeAppearance.DARK, metricsDark.appearance());
            assertEquals(18f, metricsDark.metrics().radiusMd());
            assertEquals(ThemeAppearance.DARK, skinDark.appearance());
            assertEquals(1, MarkerButtonSkin.installCount);

            for (var t : new Theme[]{paletteDark, metricsDark, skinDark}) {
                assertSame(StateLayerIndication.INSTANCE, t.extension(Indication.class));
                assertEquals(new CustomTokens("demo-m3", ThemeAppearance.DARK), t.extension(CustomTokens.class));
            }
        }
    }
}
