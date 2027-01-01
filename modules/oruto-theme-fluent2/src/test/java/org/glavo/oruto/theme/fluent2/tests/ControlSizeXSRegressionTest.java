package org.glavo.oruto.theme.fluent2.tests;

import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies Fluent 2 control heights for {@link ControlSize#XS} and unchanged `S/M/L/XL` tiers.
@NotNullByDefault
final class ControlSizeXSRegressionTest {
    /// Checks exact Fluent 2 height mapping across comfortable and compact densities.
    @Test
    void fluent2HeightsRemainStable() {
        var theme = Fluent2Theme.light();
        assertEquals(24f, theme.height(ControlSize.XS));
        assertEquals(28f, theme.height(ControlSize.S));
        assertEquals(32f, theme.height(ControlSize.M));
        assertEquals(36f, theme.height(ControlSize.L));
        assertEquals(40f, theme.height(ControlSize.XL));

        var compact = theme.withDensity(Density.COMPACT);
        assertEquals(18f, compact.height(ControlSize.XS));
        assertEquals(22f, compact.height(ControlSize.S));
        assertEquals(26f, compact.height(ControlSize.M));
        assertEquals(30f, compact.height(ControlSize.L));
        assertEquals(34f, compact.height(ControlSize.XL));
    }
}
