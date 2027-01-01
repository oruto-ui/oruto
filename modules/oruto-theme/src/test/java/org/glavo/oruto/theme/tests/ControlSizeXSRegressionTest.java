package org.glavo.oruto.theme.tests;

import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link ControlSize#XS} scaling and zero regression for `S/M/L/XL` across all densities.
@NotNullByDefault
final class ControlSizeXSRegressionTest {
    /// Checks exact neutral theme heights for `XS/S/M/L/XL` under every density preset.
    @Test
    void neutralThemeHeightsRemainStable() {
        var compact = Themes.light().withDensity(Density.COMPACT);
        assertEquals(18f, compact.height(ControlSize.XS));
        assertEquals(22f, compact.height(ControlSize.S));
        assertEquals(26f, compact.height(ControlSize.M));
        assertEquals(30f, compact.height(ControlSize.L));
        assertEquals(34f, compact.height(ControlSize.XL));

        var comfortable = Themes.light().withDensity(Density.COMFORTABLE);
        assertEquals(24f, comfortable.height(ControlSize.XS));
        assertEquals(28f, comfortable.height(ControlSize.S));
        assertEquals(32f, comfortable.height(ControlSize.M));
        assertEquals(36f, comfortable.height(ControlSize.L));
        assertEquals(40f, comfortable.height(ControlSize.XL));

        var touch = Themes.light().withDensity(Density.TOUCH);
        assertEquals(32f, touch.height(ControlSize.XS));
        assertEquals(36f, touch.height(ControlSize.S));
        assertEquals(40f, touch.height(ControlSize.M));
        assertEquals(44f, touch.height(ControlSize.L));
        assertEquals(48f, touch.height(ControlSize.XL));
    }

    /// Checks monotonic font size and padding progression starting at {@link ControlSize#XS}.
    @Test
    void fontSizeAndPaddingScaleMonotonically() {
        var theme = Themes.light();
        ControlSize[] sizes = ControlSize.values();
        assertEquals(ControlSize.XS, sizes[0]);
        for (int i = 1; i < sizes.length; i++) {
            assertTrue(theme.height(sizes[i]) > theme.height(sizes[i - 1]));
            assertTrue(theme.padding(sizes[i]) > theme.padding(sizes[i - 1]));
            assertTrue(theme.fontSize(sizes[i]) >= theme.fontSize(sizes[i - 1]));
        }
    }
}
