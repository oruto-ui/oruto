package org.glavo.oruto.platform.macos.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.macos.internal.MacosObjc.*;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// macOS release number. Unknown releases compare below all supported systems.
@NotNullByDefault
public record MacosVersion(int major, int minor, int patch) {
    /// Conservative result for an unavailable or malformed version.
    private static final MacosVersion UNKNOWN = new MacosVersion(0, 0, 0);

    /// Tests the major and minor release, including all patch levels.
    public boolean isAtLeast(int reqMajor, int reqMinor) {
        return isAtLeast(reqMajor, reqMinor, 0);
    }

    /// Compares each component in descending order of significance.
    public boolean isAtLeast(int reqMajor, int reqMinor, int reqPatch) {
        if (major != reqMajor) return major > reqMajor;
        if (minor != reqMinor) return minor > reqMinor;
        return patch >= reqPatch;
    }

    /// Parses one to three decimal components, defaulting omitted components to zero.
    public static MacosVersion parse(@Nullable String osVersionProperty) {
        if (osVersionProperty == null) return UNKNOWN;
        var value = osVersionProperty.strip();
        if (!value.matches("[0-9]+(\\.[0-9]+){0,2}")) return UNKNOWN;
        var parts = value.split("\\.");
        try {
            return new MacosVersion(Integer.parseInt(parts[0]), parts.length > 1 ? Integer.parseInt(parts[1]) : 0,
                    parts.length > 2 ? Integer.parseInt(parts[2]) : 0);
        } catch (NumberFormatException ignored) {
            return UNKNOWN;
        }
    }

    /// Returns the process release without linking AppKit on non-Mac hosts.
    public static MacosVersion current() { return Current.VERSION; }

    /// Defers native probing until a release-dependent feature is requested.
    @NotNullByDefault
    private static final class Current {
        /// Cached process release.
        static final MacosVersion VERSION = detect();
    }

    /// Prefers Foundation's release over the JVM compatibility version.
    @SuppressWarnings("try")
    private static MacosVersion detect() {
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("mac")) {
            try (var scope = pool(); var arena = Arena.ofConfined()) {
                var info = ptr(cls("NSProcessInfo"), "processInfo");
                if (responds(info, "operatingSystemVersion")) {
                    var version = (MemorySegment) msg("V", info, "operatingSystemVersion", arena);
                    return new MacosVersion((int) version.get(JAVA_LONG, 0), (int) version.get(JAVA_LONG, 8),
                            (int) version.get(JAVA_LONG, 16));
                }
            }
        }
        return parse(System.getProperty("os.version"));
    }
}
