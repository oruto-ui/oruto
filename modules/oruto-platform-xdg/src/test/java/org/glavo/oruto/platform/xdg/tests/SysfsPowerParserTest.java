package org.glavo.oruto.platform.xdg.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.xdg.internal.SysfsPowerParser;
import org.glavo.oruto.spi.host.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Synthetic sysfs fixture on every host.
@NotNullByDefault
class SysfsPowerParserTest {
    /// AC, discharging, profile changes and malformed capacity.
    @Test void supplies(@TempDir Path root) throws Exception {
        assertEquals(SystemPowerState.UNKNOWN, SysfsPowerParser.parse(root, null));
        var ac = Files.createDirectory(root.resolve("AC0"));
        Files.writeString(ac.resolve("type"), "Mains");
        Files.writeString(ac.resolve("online"), "1");
        assertEquals(PowerSource.NO_BATTERY, SysfsPowerParser.parse(root, "balanced").powerSource());
        var bat = Files.createDirectory(root.resolve("BAT0"));
        Files.writeString(bat.resolve("type"), "Battery");
        Files.writeString(bat.resolve("status"), "Charging");
        Files.writeString(bat.resolve("capacity"), "55");
        assertEquals(new SystemPowerState(PowerSource.AC_LINE, 55, true, false), SysfsPowerParser.parse(root, "balanced"));
        Files.writeString(ac.resolve("online"), "0");
        Files.writeString(bat.resolve("status"), "Discharging");
        assertEquals(new SystemPowerState(PowerSource.BATTERY, 55, false, true), SysfsPowerParser.parse(root, "power-saver"));
        Files.writeString(bat.resolve("capacity"), "bad");
        assertEquals(-1, SysfsPowerParser.parse(root, null).batteryPercent());
    }
}
