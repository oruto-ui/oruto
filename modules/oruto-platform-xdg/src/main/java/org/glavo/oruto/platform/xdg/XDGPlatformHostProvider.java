package org.glavo.oruto.platform.xdg;

import org.glavo.oruto.spi.host.*;
import java.lang.foreign.ValueLayout;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Session-aware discovery without native library initialization.
@NotNullByDefault
public final class XDGPlatformHostProvider implements PlatformHostProvider {
    /// ServiceLoader constructor.
    public XDGPlatformHostProvider() {}

    /// Stable provider identifier.
    @Override public String id() { return "xdg"; }
    /// Native presentation.
    @Override public PlatformHostKind kind() { return PlatformHostKind.NATIVE; }
    /// Desktop priority.
    @Override public int priority() { return 100; }

    /// Checks the advertised environment without connecting to a display.
    /// Supports 64-bit Linux and BSD variants (including DragonFlyBSD); AIX/Solaris X11 are excluded pending ABI verification.
    public static boolean isAvailable(String osName, long pointerBytes, @Nullable String wayland, @Nullable String x11) {
        return pointerBytes == 8 && HostEnvironmentInfo.isDesktopUnix(osName)
                && (wayland != null && !wayland.isBlank() || x11 != null && !x11.isBlank());
    }

    /// Checks this process's graphical session.
    @Override public boolean isAvailable() {
        return !HostEnvironmentInfo.isAndroidRuntime()
                && isAvailable(System.getProperty("os.name", ""), ValueLayout.ADDRESS.byteSize(),
                System.getenv("WAYLAND_DISPLAY"), System.getenv("DISPLAY"));
    }

    /// Opens the chosen protocol or prefers Wayland in automatic mode.
    @Override public XDGPlatformHost create(@Unmodifiable Map<String, String> options) {
        return new XDGPlatformHost(XDGDisplayBackend.valueOf(
                options.getOrDefault("xdg.backend", "auto").toUpperCase(Locale.ROOT)));
    }
}
