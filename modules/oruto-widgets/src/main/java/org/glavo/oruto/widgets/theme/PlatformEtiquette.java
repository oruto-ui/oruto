package org.glavo.oruto.widgets.theme;

import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.input.KeyEvent;
import org.jetbrains.annotations.NotNullByDefault;

/// Platform conventions for shortcuts and command ordering.
@SuppressWarnings("exports")
@NotNullByDefault
public record PlatformEtiquette(int primaryModifierMask, boolean confirmButtonFirst, boolean windowControlsOnRight) {
    /// Desktop convention with leading confirmation.
    public static final PlatformEtiquette WINDOWS_LINUX = new PlatformEtiquette(KeyEvent.CTRL, true, true);
    /// Command-key convention with trailing confirmation.
    public static final PlatformEtiquette MACOS = new PlatformEtiquette(KeyEvent.META, false, false);
    /// Hosts can override the local platform, including for remote windows.
    public static final EnvironmentKey<PlatformEtiquette> KEY = EnvironmentKey.of(PlatformEtiquette::current);

    /// Returns the convention of this process.
    public static PlatformEtiquette current() {
        return System.getProperty("os.name", "").startsWith("Mac") ? MACOS : WINDOWS_LINUX;
    }
}
