package org.glavo.oruto.spi.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link SystemAppearance#textScale()} compatibility, clamping, and validation.
@NotNullByDefault
final class SystemAppearanceTest {
    /// Verifies canonical constructor validation and wither helpers.
    @Test void constructorsAndWither() {
        var appearance = new SystemAppearance(ColorScheme.DARK, false, false, Color.WHITE, 1.75f, true, false);
        assertEquals(1.75f, appearance.textScale());
        assertEquals(2.0f, appearance.withTextScale(2.0f).textScale());
        assertSame(appearance, appearance.withTextScale(1.75f));

        assertThrows(IllegalArgumentException.class,
                () -> new SystemAppearance(ColorScheme.LIGHT, false, false, null, 0.25f, true, false));
        assertThrows(IllegalArgumentException.class,
                () -> new SystemAppearance(ColorScheme.LIGHT, false, false, null, 5.0f, true, false));
        assertThrows(IllegalArgumentException.class,
                () -> new SystemAppearance(ColorScheme.LIGHT, false, false, null, Float.NaN, true, false));
    }

    /// Host parser clamping gracefully normalizes invalid or extreme values.
    @Test void clampTextScaleHandlesEdgeValues() {
        assertEquals(1.0f, SystemAppearance.clampTextScale(Float.NaN));
        assertEquals(1.0f, SystemAppearance.clampTextScale(Float.POSITIVE_INFINITY));
        assertEquals(1.0f, SystemAppearance.clampTextScale(0f));
        assertEquals(1.0f, SystemAppearance.clampTextScale(-1.5f));
        assertEquals(SystemAppearance.MIN_TEXT_SCALE, SystemAppearance.clampTextScale(0.1f));
        assertEquals(SystemAppearance.MAX_TEXT_SCALE, SystemAppearance.clampTextScale(8.0f));
        assertEquals(1.25f, SystemAppearance.clampTextScale(1.25f));
    }
}
