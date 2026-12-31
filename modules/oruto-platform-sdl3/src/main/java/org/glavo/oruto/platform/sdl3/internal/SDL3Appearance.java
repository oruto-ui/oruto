package org.glavo.oruto.platform.sdl3.internal;

import java.util.function.Consumer;
import org.glavo.oruto.spi.host.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Event-driven SDL system theme.
@NotNullByDefault
public final class SDL3Appearance implements SystemAppearanceCapability {
    /// Video host.
    private final SDL3PlatformHost host;
    /// Current change receiver.
    private @Nullable Consumer<SystemAppearance> listener;

    /// Creates a system theme accessor.
    SDL3Appearance(SDL3PlatformHost host) { this.host = host; }

    /// Uses the SPI fallback for unknown themes.
    public static SystemAppearance appearance(int theme) {
        return theme == 2 ? new SystemAppearance(ColorScheme.DARK, false, false, null, 1.0f, true, false)
                : SystemAppearance.DEFAULT;
    }

    /// Reads the current native theme.
    @Override public SystemAppearance currentAppearance() {
        host.checkOpen();
        return appearance(host.sdl.getSystemTheme());
    }

    /// Replaces the change receiver.
    @Override public void setListener(@Nullable Consumer<SystemAppearance> listener) { this.listener = listener; }

    /// Reacts to a native theme change.
    void changed() { if (listener != null) listener.accept(currentAppearance()); }
}
