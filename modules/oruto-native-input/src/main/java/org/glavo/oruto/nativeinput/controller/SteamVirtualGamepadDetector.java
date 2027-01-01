package org.glavo.oruto.nativeinput.controller;

import org.glavo.oruto.spi.controller.*;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.util.Locale;
import java.util.regex.Pattern;

/// Steam and Windows duplicate-device hints.
@NotNullByDefault
public final class SteamVirtualGamepadDetector {
    /// Hexadecimal vendor and product pair.
    private static final Pattern PAIR = Pattern.compile("(?i)(?:0x)?([0-9a-f]{4})\\s*[:/]\\s*(?:0x)?([0-9a-f]{4})");
    /// Static predicates only.
    private SteamVirtualGamepadDetector() {}
    /// Identifies the XInput HID sibling.
    public static boolean isXInputDevicePath(String path) { return path.toUpperCase(Locale.ROOT).contains("IG_"); }
    /// Identifies Valve's virtual controller.
    public static boolean isValveVirtualGamepad(int vendor, int product) { return vendor == 0x28de && product == 0x11ff; }
    /// Checks the SteamDeck environment flag.
    public static boolean isSteamDeckEnvironment(@Nullable String flag) { return "1".equals(flag); }
    /// Ignores malformed VID:PID hints.
    public static boolean isHiddenBySteamInput(int vendor, int product, @Nullable String hints) {
        if (hints != null) for (String item : hints.split("[,;]")) {
            var match = PAIR.matcher(item.strip());
            if (match.matches() && Integer.parseInt(match.group(1), 16) == vendor
                    && Integer.parseInt(match.group(2), 16) == product) return true;
        }
        return false;
    }
}
