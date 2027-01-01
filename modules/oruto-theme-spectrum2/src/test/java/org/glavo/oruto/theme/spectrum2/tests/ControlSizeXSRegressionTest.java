package org.glavo.oruto.theme.spectrum2.tests;

import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies Spectrum 2 control heights for {@link ControlSize#XS} and unchanged `S/M/L/XL` tiers.
@NotNullByDefault
final class ControlSizeXSRegressionTest {
    /// Checks exact Spectrum 2 height mapping across comfortable and touch densities.
    @Test
    void spectrum2HeightsRemainStable() {
        var theme = Spectrum2Theme.light();
        assertEquals(24f, theme.height(ControlSize.XS));
        assertEquals(28f, theme.height(ControlSize.S));
        assertEquals(32f, theme.height(ControlSize.M));
        assertEquals(36f, theme.height(ControlSize.L));
        assertEquals(40f, theme.height(ControlSize.XL));

        var touch = theme.withDensity(Density.TOUCH);
        assertEquals(32f, touch.height(ControlSize.XS));
        assertEquals(36f, touch.height(ControlSize.S));
        assertEquals(40f, touch.height(ControlSize.M));
        assertEquals(44f, touch.height(ControlSize.L));
        assertEquals(48f, touch.height(ControlSize.XL));
    }
}
