package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.macos.internal.MacOSPowerParser;
import org.glavo.oruto.spi.host.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Battery capacity normalization without AppKit.
@NotNullByDefault
class MacOSPowerParserTest {
    /// Supports arbitrary capacity units and missing batteries.
    @Test void parse() {
        assertEquals(new SystemPowerState(PowerSource.BATTERY, 33, false, true),
                MacOSPowerParser.parse("Battery Power", 100, 300, false, true));
        assertEquals(new SystemPowerState(PowerSource.AC_LINE, 100, true, false),
                MacOSPowerParser.parse("AC Power", 120, 100, true, false));
        assertEquals(new SystemPowerState(PowerSource.NO_BATTERY, -1, false, false),
                MacOSPowerParser.parse(null, 0, 0, false, false));
        assertEquals(-1, MacOSPowerParser.parse("Battery Power", 10, 0, false, false).batteryPercent());
    }
}
