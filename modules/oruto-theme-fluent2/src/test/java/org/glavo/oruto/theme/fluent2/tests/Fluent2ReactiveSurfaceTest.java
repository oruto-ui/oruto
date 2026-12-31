package org.glavo.oruto.theme.fluent2.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.widgets.tests.Fluent2TestFonts;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.PowerSource;
import org.glavo.oruto.spi.host.SystemPowerState;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2Acrylic;
import org.glavo.oruto.theme.fluent2.component.Fluent2Surface;
import org.glavo.oruto.theme.fluent2.component.Fluent2SurfaceKind;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies live reactive degradation and restoration of Fluent 2 Acrylic surfaces without remounting.
@NotNullByDefault
final class Fluent2ReactiveSurfaceTest {
    private static Environment baseEnv(Theme theme) {
        return theme.environment()
                .with(TextWidget.FONTS, Fluent2TestFonts.chain())
                .with(Environment.WINDOW_FOCUSED, true)
                .with(Environment.TRANSPARENCY_ENABLED, true)
                .with(Environment.DISPLAY_MEDIUM, DisplayMedium.STANDARD)
                .with(Environment.SYSTEM_POWER, new SystemPowerState(PowerSource.AC_LINE, 100, true, false));
    }

    @Test
    void acrylicSurfaceReactsLiveToFocusTransparencyPowerDisplayAndContrast() {
        var light = Fluent2Theme.light();
        var env = baseEnv(light);
        var box = assertInstanceOf(BoxWidget.class,
                Fluent2Surface.of(Fluent2SurfaceKind.ACRYLIC_DEFAULT, Text.of("Panel")).materialize());
        var provider = new EnvironmentProvider(env, box);

        try (var h = HeadlessTestPlatform.create(new Size(240, 120), 1f, Color.WHITE)) {
            h.mount(provider, Environment.empty());
            h.commit();
            assertNotNull(box.opticalGlass(), "Acrylic must be active when focused and transparency enabled");

            // Unfocus -> immediate opaque fallback without remounting.
            var mountId = box.mountId();
            provider.setOverrides(env.with(Environment.WINDOW_FOCUSED, false));
            h.commit();
            assertEquals(mountId, box.mountId());
            assertNull(box.opticalGlass(), "Unfocused window must drop Acrylic blur immediately");

            // Focus restored -> live Acrylic returns automatically.
            provider.setOverrides(env);
            h.commit();
            assertNotNull(box.opticalGlass(), "Refocused window must restore Acrylic blur");

            // Transparency disabled -> opaque fallback.
            provider.setOverrides(env.with(Environment.TRANSPARENCY_ENABLED, false));
            h.commit();
            assertNull(box.opticalGlass(), "Disabled transparency must fall back to opaque fill");

            // Battery saver -> opaque fallback.
            provider.setOverrides(env.with(Environment.SYSTEM_POWER,
                    new SystemPowerState(PowerSource.BATTERY, 15, false, true)));
            h.commit();
            assertNull(box.opticalGlass(), "Power saver must fall back to opaque fill");

            // E-paper display -> opaque fallback.
            provider.setOverrides(env.with(Environment.DISPLAY_MEDIUM, DisplayMedium.E_PAPER));
            h.commit();
            assertNull(box.opticalGlass(), "E-paper display must fall back to opaque fill");

            // High-contrast theme -> opaque fallback.
            provider.setOverrides(baseEnv(Fluent2Theme.highContrast()));
            h.commit();
            assertNull(box.opticalGlass(), "High-contrast theme must disable Acrylic blur");
        }
    }

    @Test
    void acrylicDeclarativeFactoryMatchesSurfaceKind() {
        var surface = Fluent2Acrylic.of(Fluent2Acrylic.AcrylicKind.THIN, Text.of("Overlay"));
        assertEquals(Fluent2SurfaceKind.ACRYLIC_THIN, surface.kind());
    }
}
