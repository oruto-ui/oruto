package cloud.oruto.platform.win32.internal;

import cloud.oruto.spi.host.ColorScheme;
import cloud.oruto.spi.host.SystemAppearance;
import cloud.oruto.spi.host.SystemAppearanceCapability;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static cloud.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.nio.charset.StandardCharsets.UTF_16LE;

/// Application theme and accessibility settings of the current Windows user.
@NotNullByDefault
final class Win32Appearance implements SystemAppearanceCapability {
    /// Last observed settings.
    private SystemAppearance current = read();
    /// Optional platform-thread observer.
    private @Nullable Consumer<SystemAppearance> listener;

    /// Falls back to light colors and normal motion when settings are inaccessible.
    private static SystemAppearance read() {
        try (var arena = Arena.ofConfined()) {
            var key = arena.allocateFrom("Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", UTF_16LE);
            var value = arena.allocate(JAVA_INT);
            boolean dark = RegGetValueW.number(MemorySegment.ofAddress(0x80000001), key,
                    arena.allocateFrom("AppsUseLightTheme", UTF_16LE), 0x10, NULL, value,
                    arena.allocateFrom(JAVA_INT, 4)) == 0 && value.get(JAVA_INT, 0) == 0;
            var contrast = arena.allocate(Win32Abi.CURRENT.contrast);
            int size = (int) contrast.byteSize();
            contrast.set(JAVA_INT, 0, size);
            boolean high = SystemParametersInfoW.number(0x42, size, contrast, 0) != 0
                    && (contrast.get(JAVA_INT, 4) & 1) != 0;
            boolean reduced = SystemParametersInfoW.number(0x1042, 0, value, 0) != 0 && value.get(JAVA_INT, 0) == 0;
            return new SystemAppearance(dark ? ColorScheme.DARK : ColorScheme.LIGHT, high, reduced);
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
