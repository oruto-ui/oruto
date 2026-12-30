package org.glavo.oruto.platform.web;

import java.util.function.Consumer;
import org.glavo.oruto.spi.host.NavigationHistoryCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Browser URL history adapter backed by {@code history.pushState}, {@code replaceState}, and {@code popstate}.
@NotNullByDefault
final class WebNavigationHistory implements NavigationHistoryCapability {
    /// Sends history commands to the active interactive browser client(s).
    private final Consumer<String> sender;
    /// Current relative browser location.
    private String currentLocation = "/";
    /// Optional platform-thread listener notified on browser navigation.
    private @Nullable Consumer<String> listener;

    /// Creates a browser history adapter delivering outgoing JSON commands via {@code sender}.
    WebNavigationHistory(Consumer<String> sender) {
        this.sender = sender;
    }

    /// Returns the most recently reported relative browser location.
    @Override
    public String currentLocation() {
        return currentLocation;
    }

    /// Pushes a sanitized same-origin relative location to connected interactive clients.
    @Override
    public void pushLocation(String location) {
        String safe = NavigationHistoryCapability.sanitizeRelativeLocation(location);
        currentLocation = safe;
        sender.accept(Wire.message("history_push", 0, "location", safe));
    }

    /// Replaces the current history entry with a sanitized same-origin relative location.
    @Override
    public void replaceLocation(String location) {
        String safe = NavigationHistoryCapability.sanitizeRelativeLocation(location);
        currentLocation = safe;
        sender.accept(Wire.message("history_replace", 0, "location", safe));
    }

    /// Replaces or clears the {@code popstate} listener.
    @Override
    public void setLocationListener(@Nullable Consumer<String> listener) {
        this.listener = listener;
    }

    /// Handles an incoming {@code history_state} or {@code history_pop} wire message.
    void receive(String rawLocation, boolean notifyListener) {
        String safe;
        try {
            safe = NavigationHistoryCapability.sanitizeRelativeLocation(rawLocation);
        } catch (IllegalArgumentException ignored) {
            return;
        }
        currentLocation = safe;
        if (notifyListener && listener != null) {
            listener.accept(safe);
        }
    }
}
