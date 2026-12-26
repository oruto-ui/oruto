package org.glavo.oruto.platform.win32.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.win32.internal.Win32PowerParser;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.spi.host.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Portable status bytes and safe live shell validation.
@NotNullByDefault
class Win32PowerParserTest {
    /// Handles unknown flags without treating 255 as a charging battery.
    @Test void parse() {
        assertEquals(SystemPowerState.UNKNOWN, parse(255,255,255,0));
        assertEquals(new SystemPowerState(PowerSource.NO_BATTERY,-1,false,false), parse(1,128,50,0));
        assertEquals(new SystemPowerState(PowerSource.AC_LINE,50,true,false), parse(1,8,50,0));
        assertEquals(new SystemPowerState(PowerSource.BATTERY,17,false,true), parse(0,2,17,1));
    }

    /// Packs byte fields.
    private static SystemPowerState parse(int a, int b, int c, int d) {
        return Win32PowerParser.parse((byte) a, (byte) b, (byte) c, (byte) d);
    }

    /// Does not invoke any real application.
    @Test void live() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost()) {
            var power = Objects.requireNonNull(host.queryCapability(SystemPowerCapability.class));
            assertNotNull(power.currentPowerState());
            power.setListener(Assertions::assertNotNull);
            power.setListener(null);
            var desktop = Objects.requireNonNull(host.queryCapability(DesktopLaunchCapability.class));
            for (String value : java.util.List.of("javascript:alert(1)", "file:///foo"))
                assertThrows(IllegalArgumentException.class, () -> desktop.openUri(URI.create(value)));
            var absent = Path.of("missing-" + System.nanoTime());
            assertFalse(desktop.openPath(absent).join());
            assertFalse(desktop.revealInFileManager(absent).join());
        }
    }
}
