package cloud.oruto.platform.linux;

import cloud.oruto.spi.host.*;
import java.lang.foreign.ValueLayout;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Session-aware discovery without native library initialization.
@SuppressWarnings("exports")
@NotNullByDefault
public final class LinuxPlatformHostProvider implements PlatformHostProvider {
    /// ServiceLoader constructor.
    public LinuxPlatformHostProvider() {}

    /// Stable provider identifier.
    @Override public String id() { return "linux"; }
    /// Native presentation.
    @Override public PlatformHostKind kind() { return PlatformHostKind.NATIVE; }
    /// Desktop priority.
    @Override public int priority() { return 100; }

    /// Checks the advertised environment without connecting to a display.
    public static boolean isAvailable(String osName, long pointerBytes, @Nullable String wayland, @Nullable String x11) {
        return pointerBytes == 8 && osName.toLowerCase(Locale.ROOT).contains("linux")
                && (wayland != null && !wayland.isBlank() || x11 != null && !x11.isBlank());
    }

    /// Checks this process's graphical session.
    @Override public boolean isAvailable() {
        return isAvailable(System.getProperty("os.name"), ValueLayout.ADDRESS.byteSize(),
                System.getenv("WAYLAND_DISPLAY"), System.getenv("DISPLAY"));
    }

    /// Opens the chosen protocol or prefers Wayland in automatic mode.
    @Override public LinuxPlatformHost create(@Unmodifiable Map<String, String> options) {
        return new LinuxPlatformHost(LinuxDisplayBackend.valueOf(
                options.getOrDefault("linux.backend", "auto").toUpperCase(Locale.ROOT)));
    }
}
