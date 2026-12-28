package org.glavo.oruto.platform.xdg;

import org.glavo.oruto.spi.host.*;
import java.lang.foreign.ValueLayout;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Session-aware discovery without native library initialization.
@SuppressWarnings("exports")
@NotNullByDefault
public final class XdgPlatformHostProvider implements PlatformHostProvider {
    /// ServiceLoader constructor.
    public XdgPlatformHostProvider() {}

    /// Stable provider identifier.
    @Override public String id() { return "xdg"; }
    /// Native presentation.
    @Override public PlatformHostKind kind() { return PlatformHostKind.NATIVE; }
    /// Desktop priority.
    @Override public int priority() { return 100; }

    /// Checks the advertised environment without connecting to a display.
    public static boolean isAvailable(String osName, long pointerBytes, @Nullable String wayland, @Nullable String x11) {
        String os = osName.toLowerCase(Locale.ROOT);
        return pointerBytes == 8 && !os.contains("android")
                && (os.contains("linux") || os.contains("freebsd") || os.contains("openbsd") || os.contains("netbsd"))
                && (wayland != null && !wayland.isBlank() || x11 != null && !x11.isBlank());
    }

    /// Checks this process's graphical session.
    @Override public boolean isAvailable() {
        return !HostEnvironmentInfo.isAndroidEnvironment() && !"Dalvik".equals(System.getProperty("java.vm.name"))
                && isAvailable(System.getProperty("os.name"), ValueLayout.ADDRESS.byteSize(),
                System.getenv("WAYLAND_DISPLAY"), System.getenv("DISPLAY"));
    }

    /// Opens the chosen protocol or prefers Wayland in automatic mode.
    @Override public XdgPlatformHost create(@Unmodifiable Map<String, String> options) {
        return new XdgPlatformHost(XdgDisplayBackend.valueOf(
                options.getOrDefault("xdg.backend", "auto").toUpperCase(Locale.ROOT)));
    }
}
