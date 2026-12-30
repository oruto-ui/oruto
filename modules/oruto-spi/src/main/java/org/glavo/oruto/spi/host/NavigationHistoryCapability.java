package org.glavo.oruto.spi.host;

import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional host capability bridging in-app navigation stacks with browser URL history.
@NotNullByDefault
public interface NavigationHistoryCapability {
    /// Returns the current relative location (path plus optional query/fragment, e.g., {@code "/settings"}).
    String currentLocation();

    /// Pushes a sanitized same-origin relative location onto the host history stack.
    void pushLocation(String location);

    /// Replaces the current host history entry with a sanitized same-origin relative location.
    void replaceLocation(String location);

    /// Installs or clears the platform-thread listener notified when host history navigates.
    void setLocationListener(@Nullable Consumer<String> listener);

    /// Validates that {@code location} is a safe same-origin relative path or fragment.
    /// Rejects schemes (such as {@code https:} or {@code javascript:}), protocol-relative URLs ({@code //}),
    /// backslashes, and control characters.
    static String sanitizeRelativeLocation(String location) {
        Objects.requireNonNull(location, "location");
        if (location.isEmpty()) return "/";
        for (int i = 0; i < location.length(); i++) {
            char ch = location.charAt(i);
            if (ch <= 0x1F || ch == 0x7F || ch == '\\') {
                throw new IllegalArgumentException("Invalid character in relative location: " + location);
            }
        }
        if (location.startsWith("#")) return location;
        if (!location.startsWith("/") || location.startsWith("//")) {
            throw new IllegalArgumentException("Location must be a same-origin relative path starting with '/' or '#': " + location);
        }
        return location;
    }
}
