package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import java.lang.foreign.Arena;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Application theme and accessibility settings of the current Windows user.
@NotNullByDefault
public final class Win32Appearance implements SystemAppearanceCapability {
    /// Last observed settings.
    private SystemAppearance current = read();
    /// Optional platform-thread observer.
    private @Nullable Consumer<SystemAppearance> listener;

    /// Falls back to light colors and normal motion when settings are inaccessible.
    private static SystemAppearance read() {
        try (var arena = Arena.ofConfined();
             @Nullable var key = Win32Registry.open(0x80000001, "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", arena)) {
            boolean dark = key != null && key.number("AppsUseLightTheme", 1, arena) == 0;
            boolean transparency = key == null || parseRegistryFlag(key.number("EnableTransparency", 1, arena));
            var value = arena.allocate(JAVA_INT);
            var contrast = arena.allocate(Win32ABI.CURRENT.contrast);
            int size = (int) contrast.byteSize();
            contrast.set(JAVA_INT, 0, size);
            boolean high = SystemParametersInfoW.number(0x42, size, contrast, 0) != 0
                    && (contrast.get(JAVA_INT, 4) & 1) != 0;
            boolean reduced = SystemParametersInfoW.number(0x1042, 0, value, 0) != 0 && value.get(JAVA_INT, 0) == 0;
            @Nullable Color accent = readAccentColor(arena);
            float textScale = readTextScale(arena);
            boolean dynamicScrollbars = readDynamicScrollbars(arena);
            return new SystemAppearance(dark ? ColorScheme.DARK : ColorScheme.LIGHT, high, reduced, accent,
                    textScale, transparency, dynamicScrollbars);
        }
    }

    /// Interprets a Windows registry boolean DWORD (`0` = disabled, nonzero = enabled).
    public static boolean parseRegistryFlag(int rawValue) {
        return rawValue != 0;
    }

    /// Reads the Windows dynamic scrollbars accessibility preference without adding native symbols.
    private static boolean readDynamicScrollbars(Arena arena) {
        try (@Nullable var access = Win32Registry.open(0x80000001, "Control Panel\\Accessibility", arena)) {
            if (access == null) return true;
            return parseRegistryFlag(access.number("DynamicScrollbars", 1, arena));
        }
    }

    /// Reads the Windows Ease of Access text scale percentage (`100` = `1.0x`) without adding native symbols.
    private static float readTextScale(Arena arena) {
        try (@Nullable var access = Win32Registry.open(0x80000001, "Software\\Microsoft\\Accessibility", arena)) {
            if (access == null) return 1.0f;
            int percent = access.number("TextScaleFactor", 100, arena);
            return SystemAppearance.clampTextScale(percent / 100.0f);
        }
    }

    /// Reads the Windows DWM accent color from the registry without introducing new native symbols.
    private static @Nullable Color readAccentColor(Arena arena) {
        try (@Nullable var dwm = Win32Registry.open(0x80000001, "Software\\Microsoft\\Windows\\DWM", arena)) {
            if (dwm == null) return null;
            // AccentColor is stored as 0xAABBGGRR (COLORREF order).
            int accent = dwm.number("AccentColor", 0, arena);
            if (accent != 0) {
                return Color.srgb8(accent & 0xFF, (accent >>> 8) & 0xFF, (accent >>> 16) & 0xFF, 255);
            }
            // ColorizationColor is stored as 0xAARRGGBB.
            int colorization = dwm.number("ColorizationColor", 0, arena);
            if (colorization != 0) {
                return Color.argb8(0xFF000000 | colorization);
            }
            return null;
        }
    }

    /// Publishes only changes to the effective preferences.
    void refresh() {
        var next = read();
        if (!next.equals(current)) {
            current = next;
            if (listener != null) listener.accept(next);
        }
    }

    /// Returns the latest snapshot.
    @Override
    public SystemAppearance currentAppearance() {
        return current;
    }

    /// Replaces or clears the observer.
    @Override
    public void setListener(@Nullable Consumer<SystemAppearance> listener) {
        this.listener = listener;
    }
}
