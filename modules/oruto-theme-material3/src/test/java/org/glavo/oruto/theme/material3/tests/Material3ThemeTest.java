package org.glavo.oruto.theme.material3.tests;

import org.glavo.oruto.theme.AdaptivePolicy;
import java.time.Duration;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies `Material3Theme` dynamic switching, accessibility overrides, and `M3Ripple` idle wakeup guarantees.
@NotNullByDefault
final class Material3ThemeTest {
    /// Dynamic theme switching updates `Material3Tokens.from(env)` cleanly without losing extensions.
    @Test
    void dynamicSwitchUpdatesMaterial3Tokens() {
        var seedTeal = Color.argb8(0xFF006A6A);
        var source = Signal.of(Themes.light());
        var env = Theme.dynamic(source).environment();

        assertNull(Theme.from(env).extension(Material3Tokens.class));
        assertEquals(Material3Theme.DEFAULT_SEED, Material3Tokens.from(env).seedColor());

        source.set(Material3Theme.of(ThemeAppearance.DARK, seedTeal,
                Material3SchemeVariant.EXPRESSIVE, 0.0, Material3MotionScheme.EXPRESSIVE, Density.COMPACT));
        var tokens = Material3Tokens.from(env);
        assertEquals(seedTeal, tokens.seedColor());
        assertEquals(Material3SchemeVariant.EXPRESSIVE, tokens.variant());
        assertTrue(tokens.motion().expressive());
        assertEquals(Density.COMPACT, Theme.from(env).density());

        var hcEnv = env.with(Environment.HIGH_CONTRAST, true);
        assertEquals(1.0, Material3Tokens.from(hcEnv).contrastLevel(), 1e-6);
        assertEquals(ThemeAppearance.HIGH_CONTRAST, Theme.from(hcEnv).appearance());
        assertTrue(Material3Tokens.from(hcEnv).colors().surface().toLinearSRGB().c0() < 0.05,
                "Switching from dark to high contrast must preserve dark surface polarity");

        var hcDark = Material3Theme.highContrastDark();
        assertEquals(ThemeAppearance.HIGH_CONTRAST, hcDark.appearance());
        assertTrue(Material3Tokens.from(hcDark.environment()).colors().surface().toLinearSRGB().c0() < 0.05);

        var hcBuilderDark = Material3Theme.builder()
                .appearance(ThemeAppearance.HIGH_CONTRAST)
                .dark(true)
                .build();
        assertTrue(Material3Tokens.from(hcBuilderDark.environment()).colors().surface().toLinearSRGB().c0() < 0.05);

        var fallbackDarkHcEnv = Themes.highContrast().environment()
                .with(Environment.SYSTEM_APPEARANCE,
                        new SystemAppearance(ColorScheme.DARK, true, false, null, 1.0f, true, false));
        assertTrue(Material3Tokens.from(fallbackDarkHcEnv).colors().surface().toLinearSRGB().c0() < 0.05);

        var reducedEnv = env.with(Environment.REDUCED_MOTION, true);
        assertSame(Material3MotionScheme.REDUCED, Material3Tokens.from(reducedEnv).motion());
    }

    /// `M3Ripple` detaches to zero active tickers after release settles.
    @Test
    void rippleSettlesToZeroActiveTickers() {
        var ripple = new M3Ripple();
        var box = BoxWidget.create().size(100f, 40f);
        try (var platform = HeadlessTestPlatform.create(new Size(120, 60), 1f, Color.WHITE)) {
            platform.mount(box, Material3Theme.light().environment());
            assertEquals(0, platform.runtime().activeTickers());

            ripple.trigger(box, 20f, 20f);
            assertTrue(ripple.isActive());
            assertEquals(1, platform.runtime().activeTickers());

            ripple.release();
            for (int i = 0; i < 30; i++) {
                platform.advanceTime(Duration.ofMillis(20));
            }
            assertFalse(ripple.isActive());
            assertEquals(0, platform.runtime().activeTickers());
            // Ensure painting settled ripple produces no errors.
            var resources = new SceneRenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) -> false);
            assertDoesNotThrow(() -> {
                try (var pixels = platform.renderPixels(resources)) {
                    assertTrue(pixels.byteSize() > 0);
                }
            });
            assertEquals(0, platform.runtime().activeTickers());
        }
        assertFalse(RoundedRect.of(Rect.EMPTY, CornerRadii.ZERO).bounds().width() > 0f);
    }

    /// Reduced motion never activates a ripple ticker.
    @Test
    void rippleRespectsReducedMotion() {
        var ripple = new M3Ripple();
        var box = BoxWidget.create().size(100f, 40f);
        try (var platform = HeadlessTestPlatform.create(new Size(120, 60), 1f, Color.WHITE)) {
            platform.mount(box, Material3Theme.light().environment().with(Environment.REDUCED_MOTION, true));
            ripple.trigger(box, 50f, 20f);
            assertFalse(ripple.isActive());
            assertTrue(ripple.isVisible());
            assertEquals(0, platform.runtime().activeTickers());
            ripple.release();
            assertFalse(ripple.isVisible());
            assertEquals(0, platform.runtime().activeTickers());
        }
    }

    /// Checks MD3 motion spring damping ratios, emphasized type weights, translucent state-layer compositing,
    /// and elevation shadow parity.
    @Test
    void motionTypographyStateLayerAndElevationMatchSpec() {
        assertDampingRatio(0.9, Material3MotionScheme.STANDARD.fastSpatial());
        assertDampingRatio(0.9, Material3MotionScheme.STANDARD.defaultSpatial());
        assertDampingRatio(0.9, Material3MotionScheme.STANDARD.slowSpatial());
        assertDampingRatio(1.0, Material3MotionScheme.STANDARD.fastEffects());
        assertDampingRatio(1.0, Material3MotionScheme.STANDARD.defaultEffects());
        assertDampingRatio(1.0, Material3MotionScheme.STANDARD.slowEffects());

        assertDampingRatio(0.6, Material3MotionScheme.EXPRESSIVE.fastSpatial());
        assertDampingRatio(0.8, Material3MotionScheme.EXPRESSIVE.defaultSpatial());
        assertDampingRatio(0.8, Material3MotionScheme.EXPRESSIVE.slowSpatial());
        assertDampingRatio(1.0, Material3MotionScheme.EXPRESSIVE.fastEffects());
        assertDampingRatio(1.0, Material3MotionScheme.EXPRESSIVE.defaultEffects());
        assertDampingRatio(1.0, Material3MotionScheme.EXPRESSIVE.slowEffects());

        assertEquals(500, Material3TypeScale.EMPHASIZED.bodyLarge().fontWeight());
        assertEquals(700, Material3TypeScale.EMPHASIZED.labelLarge().fontWeight());

        Color translucentBg = Color.srgb(0f, 0f, 1f, 0.5f);
        Color mixed = M3StateLayer.composite(translucentBg, Color.srgb(1f, 0f, 0f, 1f), 0.5f);
        assertEquals(0.75f, mixed.alpha(), 0.001f);
        assertEquals(0.5f / 0.75f, mixed.toSRGB().c0(), 0.001f);
        assertEquals(0.25f / 0.75f, mixed.toSRGB().c2(), 0.001f);

        var colors = Material3Tokens.from(Material3Theme.light().environment()).colors();
        assertEquals(0f, Material3Elevation.shadow(colors, 0).color().alpha(), 0.001f);
        assertEquals(0.30f, Material3Elevation.shadow(colors, 1).color().alpha(), 0.001f);
        assertEquals(0.30f, Material3Elevation.shadow(colors, 3).color().alpha(), 0.001f);
        assertEquals(4f, Material3Elevation.shadow(colors, 5).offsetY(), 0.001f);
    }

    /// Asserts the damping ratio `c / (2 * sqrt(k * m))` of a spring spec.
    private static void assertDampingRatio(double expected, SpringSpec spec) {
        double actual = spec.damping() / (2.0 * Math.sqrt(spec.stiffness() * spec.mass()));
        assertEquals(expected, actual, 0.001);
    }

    /// Appearance changes retain adaptive defaults.
    @Test void adaptivePolicy() {
        var theme = Material3Theme.light();
        assertSame(AdaptivePolicy.MATERIAL_3, theme.extension(AdaptivePolicy.class));
        assertSame(AdaptivePolicy.MATERIAL_3, theme.withAppearance(ThemeAppearance.DARK).extension(AdaptivePolicy.class));
    }

    /// systemDynamic(Environment) reads dark, light, and high-contrast from Environment.SYSTEM_APPEARANCE.
    @Test void systemDynamicReadsSystemAppearance() {
        var darkEnv = org.glavo.oruto.core.environment.Environment.empty()
                .with(org.glavo.oruto.core.environment.Environment.SYSTEM_APPEARANCE,
                        new org.glavo.oruto.spi.host.SystemAppearance(
                                org.glavo.oruto.spi.host.ColorScheme.DARK, false, false,
                                Color.srgb(0.2f, 0.6f, 0.9f, 1f), 1f, false, false));
        assertEquals(ThemeAppearance.DARK, Material3Theme.systemDynamic(darkEnv).appearance());

        var hcEnv = org.glavo.oruto.core.environment.Environment.empty()
                .with(org.glavo.oruto.core.environment.Environment.SYSTEM_APPEARANCE,
                        new org.glavo.oruto.spi.host.SystemAppearance(
                                org.glavo.oruto.spi.host.ColorScheme.LIGHT, true, false,
                                null, 1f, false, false));
        assertEquals(ThemeAppearance.HIGH_CONTRAST, Material3Theme.systemDynamic(hcEnv).appearance());
    }

    /// Renders the common HyperlinkButton, ToggleButton, and SplitButton controls under Material 3 skins.
    @Test void rendersCommonButtonsAndSplitButton() {
        var root = FlexWidget.create(FlexDirection.BLOCK).gap(8).children(
                org.glavo.oruto.widgets.HyperlinkButtonWidget.of("Docs", () -> {}).underlineOnHoverOnly(false),
                org.glavo.oruto.widgets.ToggleButtonWidget.of("Pin", true, _ -> {}),
                org.glavo.oruto.widgets.SplitButtonWidget.of("Run", () -> {},
                        java.util.List.of(org.glavo.oruto.widgets.MenuItem.of("Debug", () -> {}))));
        try (var app = HeadlessTestPlatform.create(new Size(260, 180), 1f, Color.WHITE)) {
            app.mount(root, Material3Theme.light().environment());
            app.commit();
            try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                assertTrue(pixels.byteSize() > 0);
            }
        }
    }
}
