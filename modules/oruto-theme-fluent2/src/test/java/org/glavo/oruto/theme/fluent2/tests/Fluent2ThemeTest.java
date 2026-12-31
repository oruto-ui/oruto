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
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.SliderWidget;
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

        assertTrue(Fluent2Tokens.contrastRatio(light.palette().accent(), light.palette().onAccent()) >= 4.5f);
        assertTrue(Fluent2Tokens.contrastRatio(dark.palette().accent(), dark.palette().onAccent()) >= 4.5f);

        var custom = Fluent2Theme.fromAccent(Color.srgb(0.8f, 0.2f, 0.4f), false);
        assertTrue(Fluent2Tokens.contrastRatio(custom.palette().accent(), custom.palette().onAccent()) >= 4.5f);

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
