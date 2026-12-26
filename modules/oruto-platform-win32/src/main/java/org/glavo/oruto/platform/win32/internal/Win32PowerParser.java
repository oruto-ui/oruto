package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;

/// Decodes the unsigned SYSTEM_POWER_STATUS prefix.
@NotNullByDefault
public final class Win32PowerParser {
    /// Static conversion only.
    private Win32PowerParser() {}

    /// Treats 255 as unknown flags, not a combination of all battery states.
    public static SystemPowerState parse(byte ac, byte battery, byte life, byte status) {
        boolean saver = (status & 1) != 0;
        int flags = Byte.toUnsignedInt(battery), percent = Byte.toUnsignedInt(life);
        if (flags != 255 && (flags & 128) != 0) return new SystemPowerState(PowerSource.NO_BATTERY, -1, false, saver);
        var source = ac == 1 ? PowerSource.AC_LINE : ac == 0 ? PowerSource.BATTERY : PowerSource.UNKNOWN;
        return new SystemPowerState(source, percent <= 100 ? percent : -1, flags != 255 && (flags & 8) != 0, saver);
    }
}
