package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.macos.internal.MacosPowerParser;
import org.glavo.oruto.spi.host.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Battery capacity normalization without AppKit.
@NotNullByDefault
class MacosPowerParserTest {
    /// Supports arbitrary capacity units and missing batteries.
    @Test void parse() {
        assertEquals(new SystemPowerState(PowerSource.BATTERY, 33, false, true),
                MacosPowerParser.parse("Battery Power", 100, 300, false, true));
        assertEquals(new SystemPowerState(PowerSource.AC_LINE, 100, true, false),
                MacosPowerParser.parse("AC Power", 120, 100, true, false));
        assertEquals(new SystemPowerState(PowerSource.NO_BATTERY, -1, false, false),
                MacosPowerParser.parse(null, 0, 0, false, false));
        assertEquals(-1, MacosPowerParser.parse("Battery Power", 10, 0, false, false).batteryPercent());
    }
}
