package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/// Read-only runtime and display session hints for backend selection.
@NotNullByDefault
public record HostEnvironmentInfo(String osName, String osVersion, String arch, boolean sixtyFourBit,
                                  int availableProcessors, long maxHeapBytes, boolean headlessSession,
                                  @Nullable String sessionType) {
    /// Recognizes Android runtimes that report Linux as their operating system.
    public static boolean isAndroidEnvironment(String osName, @Nullable String androidRoot, @Nullable String androidData) {
        return osName.toLowerCase(Locale.ROOT).contains("android") || present(androidRoot) || present(androidData);
    }

    /// Checks Android session hints without loading a native library.
    public static boolean isAndroidEnvironment() {
        return isAndroidEnvironment(System.getProperty("os.name", ""),
                System.getenv("ANDROID_ROOT"), System.getenv("ANDROID_DATA"));
    }

    /// Samples JVM properties and session hints without opening a display or loading native drivers.
    public static HostEnvironmentInfo current() {
        var runtime = Runtime.getRuntime();
        String name = System.getProperty("os.name", "");
        String os = name.toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "");
        boolean android = isAndroidEnvironment(name, System.getenv("ANDROID_ROOT"), System.getenv("ANDROID_DATA"));
        boolean haiku = os.contains("haiku");
        boolean unix = !haiku && (os.contains("linux") || os.contains("bsd"));
        boolean wayland = present(System.getenv("WAYLAND_DISPLAY"));
        boolean x11 = present(System.getenv("DISPLAY"));
        @Nullable String hint = System.getenv("XDG_SESSION_TYPE");
        @Nullable String session;
        if (haiku) session = "haiku";
        else if (android) session = "android";
        else if (os.startsWith("windows")) session = "win32";
        else if (os.contains("mac") || os.contains("darwin")) session = "macos";
        else if (os.contains("browser") || arch.startsWith("wasm")) session = "browser";
        else if (wayland || "wayland".equalsIgnoreCase(hint)) session = "wayland";
        else if (x11 || "x11".equalsIgnoreCase(hint)) session = "x11";
        else session = "tty".equalsIgnoreCase(hint) ? "tty" : null;
        boolean headless = Boolean.getBoolean("java.awt.headless") || !android && unix && !wayland && !x11;
        // The portable SPI cannot reference the foreign address layout.
        boolean wide = switch (System.getProperty("sun.arch.data.model", "")) {
            case "64" -> true;
            case "32" -> false;
            default -> arch.contains("64") || arch.equals("s390x") || arch.equals("sparcv9");
        };
        return new HostEnvironmentInfo(name, System.getProperty("os.version", ""), arch, wide,
                runtime.availableProcessors(), runtime.maxMemory(), headless, session);
    }

    /// Blank display names do not identify a session.
    private static boolean present(@Nullable String value) { return value != null && !value.isBlank(); }
}
