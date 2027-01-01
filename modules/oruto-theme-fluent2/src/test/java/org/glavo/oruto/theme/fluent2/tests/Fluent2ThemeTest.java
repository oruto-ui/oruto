package org.glavo.oruto.theme.fluent2.tests;

import java.lang.foreign.ValueLayout;
import java.util.Arrays;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.PowerSource;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemPowerState;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.AdaptivePolicy;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.fluent2.Fluent2Acrylic;
import org.glavo.oruto.theme.fluent2.Fluent2ElevationBorder;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.theme.fluent2.Fluent2Tokens;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.HyperlinkButtonWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.SplitButtonWidget;
import org.glavo.oruto.widgets.ToggleButtonWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests Fluent 2 presets, WCAG AA contrast, gradient elevation borders, Acrylic fallback, and CPU rendering.
@NotNullByDefault
final class Fluent2ThemeTest {
    /// Verifies presets, AdaptivePolicy.FLUENT_2, dynamic accent resolution, and WCAG AA contrast.
    @Test void presetsContrastAndResolve() {
        var light = Fluent2Theme.light();
        var dark = Fluent2Theme.dark();
        var hc = Fluent2Theme.highContrast();
        assertEquals(ThemeAppearance.LIGHT, light.appearance());
        assertEquals(ThemeAppearance.DARK, dark.appearance());
        assertEquals(ThemeAppearance.HIGH_CONTRAST, hc.appearance());
        assertSame(AdaptivePolicy.FLUENT_2, light.extension(AdaptivePolicy.class));
        assertSame(AdaptivePolicy.FLUENT_2, dark.extension(AdaptivePolicy.class));

        assertTrue(org.glavo.oruto.theme.ThemeContrast.contrastRatio(light.palette().accent(), light.palette().onAccent()) >= 4.5f);
        assertTrue(org.glavo.oruto.theme.ThemeContrast.contrastRatio(dark.palette().accent(), dark.palette().onAccent()) >= 4.5f);

        var custom = Fluent2Theme.fromAccent(Color.srgb(0.8f, 0.2f, 0.4f), false);
        assertTrue(org.glavo.oruto.theme.ThemeContrast.contrastRatio(custom.palette().accent(), custom.palette().onAccent()) >= 4.5f);
        var customDark = Fluent2Theme.fromAccent(Color.srgb(0.8f, 0.2f, 0.4f), true);
        assertTrue(org.glavo.oruto.theme.ThemeContrast.contrastRatio(customDark.palette().accent(), customDark.palette().onAccent()) >= 4.5f);

        for (var theme : new Theme[]{light, dark, custom, customDark}) {
            var p = theme.palette();
            assertEquals(1.0f, p.textPrimary().alpha(), 1e-5f);
            assertEquals(1.0f, p.textSecondary().alpha(), 1e-5f);
            assertEquals(1.0f, p.textDisabled().alpha(), 1e-5f);
            assertEquals(1.0f, p.focusRing().alpha(), 1e-5f);
            assertTrue(org.glavo.oruto.theme.ThemeContrast.contrastRatio(p.textPrimary(), p.surface()) >= 12.0f);
            assertTrue(org.glavo.oruto.theme.ThemeContrast.contrastRatio(p.textPrimary(), p.canvas()) >= 12.0f);
            assertTrue(org.glavo.oruto.theme.ThemeContrast.contrastRatio(p.textSecondary(), p.surface()) >= 5.0f);
            assertTrue(org.glavo.oruto.theme.ThemeContrast.contrastRatio(p.textSecondary(), p.canvas()) >= 5.0f);
        }

        assertSame(hc, Fluent2Theme.resolve(new SystemAppearance(ColorScheme.DARK, true, false, null, 1.0f, true, false)));
        assertSame(dark, Fluent2Theme.resolve(new SystemAppearance(ColorScheme.DARK, false, false, null, 1.0f, true, false)));
        assertSame(light, Fluent2Theme.resolve(new SystemAppearance(ColorScheme.LIGHT, false, false, null, 1.0f, true, false)));
    }

    /// Verifies Fluent2ElevationBorder emits non-degenerate vertical LinearGradient brushes.
    @Test void elevationBorderGradients() {
        var bounds = new Rect(0f, 0f, 120f, 32f);
        for (boolean dark : new boolean[]{false, true}) {
            for (boolean pressed : new boolean[]{false, true}) {
                for (boolean accent : new boolean[]{false, true}) {
                    var brush = Fluent2ElevationBorder.controlBorder(bounds, dark, pressed, accent);
                    assertInstanceOf(LinearGradient.class, brush);
                    var lg = (LinearGradient) brush;
                    assertEquals(2, lg.stops().size());
                    assertNotEquals(lg.start(), lg.end());
                }
            }
        }
    }

    /// Verifies Fluent2Acrylic applies OpticalGlassSpec when active and degrades on unfocused,
    /// transparency-off, e-paper, and battery-saver environments.
    @Test void acrylicFallbackMatrix() {
        var activeEnv = Fluent2Theme.light().environment()
                .with(Environment.WINDOW_FOCUSED, true)
                .with(Environment.TRANSPARENCY_ENABLED, true)
                .with(Environment.DISPLAY_MEDIUM, DisplayMedium.STANDARD)
                .with(Environment.SYSTEM_POWER, new SystemPowerState(PowerSource.AC_LINE, 100, true, false));
        var box = BoxWidget.create();
        Fluent2Acrylic.apply(box, Fluent2Acrylic.AcrylicKind.DEFAULT, activeEnv);
        assertNotNull(box.opticalGlass());

        Fluent2Acrylic.apply(box, Fluent2Acrylic.AcrylicKind.DEFAULT,
                activeEnv.with(Environment.WINDOW_FOCUSED, false));
        assertNull(box.opticalGlass());

        Fluent2Acrylic.apply(box, Fluent2Acrylic.AcrylicKind.DEFAULT,
                activeEnv.with(Environment.TRANSPARENCY_ENABLED, false));
        assertNull(box.opticalGlass());

        Fluent2Acrylic.apply(box, Fluent2Acrylic.AcrylicKind.DEFAULT,
                activeEnv.with(Environment.DISPLAY_MEDIUM, DisplayMedium.E_PAPER));
        assertNull(box.opticalGlass());

        Fluent2Acrylic.apply(box, Fluent2Acrylic.AcrylicKind.DEFAULT,
                activeEnv.with(Environment.SYSTEM_POWER, new SystemPowerState(PowerSource.BATTERY, 15, false, true)));
        assertNull(box.opticalGlass());
    }

    /// Verifies CPURenderer linear-light blending yields authentic WinUI 3 sRGB gray levels.
    @Test void linearCompositingMatchesExpectedSRGBPixels() {
        var light = Fluent2Tokens.LIGHT;
        var dark = Fluent2Tokens.DARK;

        int lightPrimary = sampleBlendedRGB(light.surface(), light.textPrimary());
        assertRGBChannelInRange("light textPrimary", lightPrimary, 0x00, 0x24);

        int lightSecondary = sampleBlendedRGB(light.surface(), light.textSecondary());
        assertRGBChannelInRange("light textSecondary", lightSecondary, 0x50, 0x6A);

        int lightHover = sampleBlendedRGB(light.surface(), light.surfaceHover());
        assertRGBChannelInRange("light surfaceHover", lightHover, 0xEA, 0xF7);

        int darkHover = sampleBlendedRGB(dark.surface(), dark.surfaceHover());
        assertRGBChannelInRange("dark surfaceHover", darkHover, 0x36, 0x4A);
    }

    /// Renders {@code overlay} over {@code background} with CPURenderer and returns packed 0xRRGGBB center pixel.
    private static int sampleBlendedRGB(Color background, Color overlay) {
        var patch = BoxWidget.create().size(16f, 16f).style(s -> s.background(Brush.solid(overlay)));
        try (var app = HeadlessTestPlatform.create(new Size(16f, 16f), 1f, background)) {
            app.mount(patch, Environment.empty());
            app.commit();
            try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                var seg = pixels.segment();
                int offset = 8 * pixels.strideBytes() + 8 * 4;
                int r = Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, offset));
                int g = Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, offset + 1));
                int b = Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, offset + 2));
                return (r << 16) | (g << 8) | b;
            }
        }
    }

    /// Asserts R, G, and B channels of a neutral gray sample lie within {@code [min, max]}.
    private static void assertRGBChannelInRange(String label, int rgb, int min, int max) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        assertTrue(r >= min && r <= max && g >= min && g <= max && b >= min && b <= max,
                () -> label + " expected in [0x%02X, 0x%02X] but got #%06X".formatted(min, max, rgb));
    }

    /// Renders a representative Fluent 2 form under light, dark, and high-contrast themes.
    @Test void cpuRenderProducesDistinctThemes() {
        byte[] lightPixels = renderSample(Fluent2Theme.light());
        byte[] darkPixels = renderSample(Fluent2Theme.dark());
        byte[] hcPixels = renderSample(Fluent2Theme.highContrast());
        assertFalse(Arrays.equals(lightPixels, darkPixels));
        assertFalse(Arrays.equals(darkPixels, hcPixels));
        assertFalse(Arrays.equals(lightPixels, hcPixels));
    }

    /// Renders a small Fluent 2 widget form to RGBA bytes via HeadlessTestPlatform.
    private static byte[] renderSample(Theme theme) {
        var env = theme.environment();
        var card = BoxWidget.create();
        Fluent2Acrylic.apply(card, Fluent2Acrylic.AcrylicKind.DEFAULT, env);
        card.child(FlexWidget.create(FlexDirection.BLOCK).gap(8).children(
                ActionButtonWidget.of("Apply", () -> {}),
                HyperlinkButtonWidget.of("Docs", () -> {}),
                ToggleButtonWidget.of("Pin", true, _ -> {}),
                SplitButtonWidget.of("Run", () -> {}, java.util.List.of(MenuItem.of("Debug", () -> {}))),
                ToggleSwitchWidget.of("Enable", true),
                SliderWidget.of(0.0, 1.0, 0.1, 0.5),
                ProgressBarWidget.of(0.6f)));
        try (var app = HeadlessTestPlatform.create(new Size(240f, 160f), 1f, theme.palette().canvas())) {
            app.mount(card, env);
            app.commit();
            try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                return pixels.segment().toArray(ValueLayout.JAVA_BYTE);
            }
        }
    }
}
