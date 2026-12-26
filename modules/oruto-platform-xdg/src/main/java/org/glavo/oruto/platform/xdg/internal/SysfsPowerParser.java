package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import java.io.IOException;
import java.nio.file.*;

/// Linux power supply snapshots with an optional desktop profile.
@NotNullByDefault
public final class SysfsPowerParser {
    /// Static parser.
    private SysfsPowerParser() {}

    /// Missing, inaccessible and hot-unplugged attributes are unknown.
    private static String read(Path dir, String attribute) {
        try { return Files.readString(dir.resolve(attribute)).strip(); }
        catch (IOException | SecurityException missing) { return ""; }
    }

    /// Averages valid battery percentages and prefers explicit mains state.
    public static SystemPowerState parse(Path root, @Nullable String profile) {
        boolean battery = false, charging = false, discharging = false, mains = false, online = false;
        boolean saver = "power-saver".equals(profile);
        int count = 0, total = 0;
        try (var items = Files.newDirectoryStream(root)) {
            for (Path supply : items) {
                switch (read(supply, "type")) {
                    case "Mains", "USB", "USB_C" -> {
                        String value = read(supply, "online");
                        mains |= value.equals("0") || value.equals("1");
                        online |= value.equals("1");
                    }
                    case "Battery" -> {
                        if (read(supply, "scope").equals("Device") || read(supply, "present").equals("0")) continue;
                        battery = true;
                        String state = read(supply, "status");
                        charging |= state.equals("Charging");
                        discharging |= state.equals("Discharging");
                        try {
                            int value = Integer.parseInt(read(supply, "capacity"));
                            if (value >= 0 && value <= 100) { total += value; count++; }
                        } catch (NumberFormatException ignored) { /* Optional capacity. */ }
                    }
                }
            }
        } catch (IOException | DirectoryIteratorException | SecurityException ignored) { /* No sysfs on BSD. */ }
        PowerSource source = !battery ? (mains ? PowerSource.NO_BATTERY : PowerSource.UNKNOWN)
                : online || charging ? PowerSource.AC_LINE : mains || discharging ? PowerSource.BATTERY : PowerSource.UNKNOWN;
        return new SystemPowerState(source, count == 0 ? -1 : Math.round((float) total / count), charging, saver);
    }
}
