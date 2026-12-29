package org.glavo.oruto.theme.material3.tests;

import java.time.Duration;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.render.cpu.ImageResourceResolver;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.widgets.theme.Density;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.glavo.oruto.widgets.theme.Themes;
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
        assertTrue(Material3Tokens.from(hcEnv).colors().surface().toLinearSrgb().c0() < 0.05,
                "Switching from dark to high contrast must preserve dark surface polarity");

        var hcDark = Material3Theme.highContrastDark();
        assertEquals(ThemeAppearance.HIGH_CONTRAST, hcDark.appearance());
        assertTrue(Material3Tokens.from(hcDark.environment()).colors().surface().toLinearSrgb().c0() < 0.05);

        var hcBuilderDark = Material3Theme.builder()
                .appearance(ThemeAppearance.HIGH_CONTRAST)
                .dark(true)
                .build();
        assertTrue(Material3Tokens.from(hcBuilderDark.environment()).colors().surface().toLinearSrgb().c0() < 0.05);

        var fallbackDarkHcEnv = Themes.highContrast().environment()
                .with(Environment.SYSTEM_APPEARANCE, new SystemAppearance(ColorScheme.DARK, true, false));
        assertTrue(Material3Tokens.from(fallbackDarkHcEnv).colors().surface().toLinearSrgb().c0() < 0.05);

        var reducedEnv = env.with(Environment.REDUCED_MOTION, true);
        assertSame(Material3MotionScheme.REDUCED, Material3Tokens.from(reducedEnv).motion());
    }

    /// `M3Ripple` detaches to zero active tickers after release settles.
    @Test
    void rippleSettlesToZeroActiveTickers() {
        var ripple = new M3Ripple();
        var box = Box.create().size(100f, 40f);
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
            var resources = new RenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) -> false);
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
        var box = Box.create().size(100f, 40f);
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
}
