package org.glavo.oruto.platform.sdl3;

import java.util.Map;
import org.glavo.oruto.platform.sdl3.internal.Sdl3PlatformHost;
import org.glavo.oruto.spi.host.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Optional SDL3 desktop provider below native desktop hosts and above direct console hosts.
@NotNullByDefault
public final class Sdl3PlatformHostProvider implements PlatformHostProvider {
    /// Service loader constructor.
    public Sdl3PlatformHostProvider() {}

    /// Stable selector name.
    @Override public String id() { return "sdl3"; }

    /// Uses the installed SDL video subsystem.
    @Override public PlatformHostKind kind() { return PlatformHostKind.NATIVE; }

    /// Prefer OS-specific integrations when available.
    @Override public int priority() { return 70; }

    /// Probes the library without initializing video or creating a window.
    @Override public boolean isAvailable() {
        try {
            if (Thread.currentThread().isVirtual() || Boolean.getBoolean("java.awt.headless")
                    || HostEnvironmentInfo.isAndroidEnvironment()) return false;
            var os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
            if (os.startsWith("windows")) {
                if ("Services".equalsIgnoreCase(System.getenv("SESSIONNAME"))
                        || present("SSH_CONNECTION") || present("SSH_CLIENT")) return false;
            } else if (!os.contains("haiku") && !os.contains("mac") && !os.contains("darwin")
                    && !present("DISPLAY") && !present("WAYLAND_DISPLAY")
                    && !present("SDL_VIDEODRIVER") && !present("SDL_VIDEO_DRIVER")) return false;
            return Sdl3PlatformHost.available();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /// Ignores empty environment variables.
    private static boolean present(String name) {
        return !System.getenv().getOrDefault(name, "").isBlank();
    }

    /// Opens SDL3 with the requested library, video driver, renderer and presentation mode.
    @Override public PlatformHost create(@Unmodifiable Map<String, String> options) {
        return new Sdl3PlatformHost(options);
    }
}
