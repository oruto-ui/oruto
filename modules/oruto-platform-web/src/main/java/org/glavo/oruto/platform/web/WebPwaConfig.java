package org.glavo.oruto.platform.web;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable Progressive Web App metadata and icons served optionally by [WebPlatformHost].
/// Enabling this config publishes a Web App Manifest, PNG icons, and an optional navigation-fallback
/// Service Worker without caching authenticated HTML, cookies, or WebSocket traffic.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebPwaConfig {
    /// Allowed Web App Manifest `display` values.
    private static final @Unmodifiable Set<String> VALID_DISPLAY_MODES =
            Set.of("standalone", "minimal-ui", "fullscreen", "browser");

    /// One PNG icon exposed for installation.
    @NotNullByDefault
    @SuppressWarnings("exports")
    public record Icon(int size, byte @Unmodifiable [] pngBytes, boolean maskable) {
        /// Validates positive dimensions and defensively copies the PNG bytes.
        public Icon {
            if (size <= 0) throw new IllegalArgumentException("Icon size must be positive");
            Objects.requireNonNull(pngBytes, "pngBytes");
            if (pngBytes.length == 0) throw new IllegalArgumentException("Icon PNG bytes must not be empty");
            pngBytes = pngBytes.clone();
        }

        /// Returns a fresh copy of the icon's PNG payload.
        @Override public byte @Unmodifiable [] pngBytes() { return pngBytes.clone(); }

        /// Compares size, maskability, and raw PNG bytes.
        @Override public boolean equals(@Nullable Object other) {
            return other instanceof Icon icon
                    && size == icon.size
                    && maskable == icon.maskable
                    && Arrays.equals(pngBytes, icon.pngBytes);
        }

        /// Computes a hash code incorporating size, maskability, and PNG payload.
        @Override public int hashCode() {
            return Objects.hash(size, maskable, Arrays.hashCode(pngBytes));
        }

        /// Describes the icon without printing raw PNG bytes.
        @Override public String toString() {
            return "Icon[size=" + size + ", maskable=" + maskable + ", bytes=" + pngBytes.length + "]";
        }
    }

    /// Unique key enforcing at most one icon per `(size, maskable)` pair.
    @NotNullByDefault
    private record IconKey(int size, boolean maskable) {}

    /// Full application name shown during installation.
    private final String name;
    /// Short launcher label, defaulting to `name`.
    private final String shortName;
    /// Optional human-readable description.
    private final @Nullable String description;
    /// Browser chrome and title bar tint color.
    private final String themeColor;
    /// Splash screen background color.
    private final String backgroundColor;
    /// Preferred manifest display mode.
    private final String display;
    /// Immutable list of PNG icons exposed by the server.
    private final @Unmodifiable List<Icon> icons;
    /// Whether `/sw.js` is served for the installable shell.
    private final boolean serviceWorkerEnabled;

    /// Validates all fields and snapshots the icon list.
    private WebPwaConfig(Builder b) {
        name = requireNonBlank(b.name, "name");
        shortName = b.shortName == null ? name : requireNonBlank(b.shortName, "shortName");
        description = b.description == null || b.description.isBlank() ? null : b.description;
        themeColor = requireNonBlank(b.themeColor, "themeColor");
        backgroundColor = requireNonBlank(b.backgroundColor, "backgroundColor");
        display = requireNonBlank(b.display, "display");
        if (!VALID_DISPLAY_MODES.contains(display)) {
            throw new IllegalArgumentException("Unsupported display mode: " + display);
        }
        var seen = new HashSet<IconKey>();
        for (Icon icon : b.icons) {
            Objects.requireNonNull(icon, "icon");
            if (!seen.add(new IconKey(icon.size(), icon.maskable()))) {
                throw new IllegalArgumentException(
                        "Duplicate icon for size " + icon.size() + " (maskable=" + icon.maskable() + ")");
            }
        }
        icons = List.copyOf(b.icons);
        serviceWorkerEnabled = b.serviceWorkerEnabled;
    }

    /// Rejects null or blank configuration strings.
    private static String requireNonBlank(@Nullable String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    /// Starts building a PWA config with an empty name that must be set before [#build()].
    public static Builder builder() { return new Builder(); }

    /// Starts building a PWA config with the given application name.
    public static Builder builder(String name) { return new Builder().name(name); }

    /// Full application name.
    public String name() { return name; }

    /// Short launcher name.
    public String shortName() { return shortName; }

    /// Optional application description.
    public @Nullable String description() { return description; }

    /// Manifest and meta `theme-color`.
    public String themeColor() { return themeColor; }

    /// Manifest `background_color`.
    public String backgroundColor() { return backgroundColor; }

    /// Manifest `display` mode.
    public String display() { return display; }

    /// Configured PNG icons in declaration order.
    public @Unmodifiable List<Icon> icons() { return icons; }

    /// Whether `/sw.js` is served and registered by the client shell.
    public boolean serviceWorkerEnabled() { return serviceWorkerEnabled; }

    /// Builds an immutable [WebPwaConfig].
    @NotNullByDefault
    public static final class Builder {
        /// Required full application name.
        private @Nullable String name;
        /// Optional compact launcher label.
        private @Nullable String shortName;
        /// Optional description.
        private @Nullable String description;
        /// Default theme color matching the standard Oruto light shell.
        private String themeColor = "#f3f5fa";
        /// Default background color matching the standard Oruto light shell.
        private String backgroundColor = "#f3f5fa";
        /// Default display mode.
        private String display = "standalone";
        /// Accumulated icon entries.
        private final List<Icon> icons = new ArrayList<>();
        /// Whether to serve the minimal offline-fallback Service Worker.
        private boolean serviceWorkerEnabled = true;

        /// Starts with standalone defaults and no icons.
        public Builder() {}

        /// Sets the required full application name.
        public Builder name(String value) {
            name = value;
            return this;
        }

        /// Sets the short launcher label; defaults to `name` when null.
        public Builder shortName(@Nullable String value) {
            shortName = value;
            return this;
        }

        /// Sets the optional manifest description.
        public Builder description(@Nullable String value) {
            description = value;
            return this;
        }

        /// Sets the manifest and HTML `theme-color`.
        public Builder themeColor(String value) {
            themeColor = value;
            return this;
        }

        /// Sets the manifest `background_color`.
        public Builder backgroundColor(String value) {
            backgroundColor = value;
            return this;
        }

        /// Sets the manifest `display` mode (`standalone`, `minimal-ui`, `fullscreen`, or `browser`).
        public Builder display(String value) {
            display = value;
            return this;
        }

        /// Appends one validated PNG icon entry.
        public Builder addIcon(Icon icon) {
            icons.add(Objects.requireNonNull(icon, "icon"));
            return this;
        }

        /// Appends one PNG icon from raw dimensions and payload bytes.
        public Builder addIcon(int size, byte[] pngBytes, boolean maskable) {
            return addIcon(new Icon(size, pngBytes, maskable));
        }

        /// Replaces the configured icon list.
        public Builder icons(List<Icon> values) {
            Objects.requireNonNull(values, "values");
            var copy = List.copyOf(values);
            icons.clear();
            icons.addAll(copy);
            return this;
        }

        /// Enables or disables serving `/sw.js`.
        public Builder serviceWorkerEnabled(boolean value) {
            serviceWorkerEnabled = value;
            return this;
        }

        /// Validates all fields and returns an immutable configuration.
        public WebPwaConfig build() { return new WebPwaConfig(this); }
    }
}
