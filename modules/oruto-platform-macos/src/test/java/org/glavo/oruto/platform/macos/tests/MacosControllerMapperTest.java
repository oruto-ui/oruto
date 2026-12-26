package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.platform.macos.internal.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import static org.glavo.oruto.platform.macos.internal.MacosControllerMapper.*;

/// GameController conversions without loading AppKit.
@NotNullByDefault
final class MacosControllerMapperTest {
    /// Optional product names and telemetry.
    @Test void controls() {
        for (var name : new String[]{"DualSense", "DualShock", "PlayStation"})
            assertEquals(ControllerGlyphStyle.PLAYSTATION, inferGlyphStyle(null, name));
        for (var name : new String[]{"Switch Pro", "Joy-Con", "Nintendo"})
            assertEquals(ControllerGlyphStyle.NINTENDO, inferGlyphStyle(name, null));
        assertEquals(ControllerGlyphStyle.XBOX, inferGlyphStyle("Xbox", null));
        assertEquals(ControllerGlyphStyle.STEAM_DECK, inferGlyphStyle("Steam Deck", null));
        assertEquals(ControllerGlyphStyle.GENERIC, inferGlyphStyle(null, null));
        assertEquals(-1, normalizeStickY(2));
        assertEquals(.5f, normalizeStickY(-.5f));
        assertEquals(-1, batteryPercent(Float.NaN));
        assertEquals(-1, batteryPercent(-1));
        assertEquals(63, batteryPercent(.63f));
        assertEquals(100, batteryPercent(2));
        assertTrue(isCharging(2));
        assertFalse(isCharging(3));
    }
}
