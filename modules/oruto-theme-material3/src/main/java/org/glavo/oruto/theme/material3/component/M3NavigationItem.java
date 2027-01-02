package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable destination or section descriptor shared by `M3NavigationBarWidget`, `M3NavigationRailWidget`, and `M3NavigationDrawerWidget`.
@NotNullByDefault
public record M3NavigationItem(
        String id,
        String label,
        @Nullable WidgetSource icon,
        @Nullable WidgetSource selectedIcon,
        @Nullable String badge) {
    /// Internal prefix distinguishing section heading entries from interactive destinations.
    private static final String SECTION_PREFIX = "\0section:";

    /// Rejects null required destination fields.
    public M3NavigationItem {
        Objects.requireNonNull(id);
        Objects.requireNonNull(label);
    }

    /// Creates a navigation destination without a separate selected icon or badge.
    public static M3NavigationItem of(String id, String label, @Nullable WidgetSource icon) {
        return new M3NavigationItem(id, label, icon, null, null);
    }

    /// Creates a navigation destination with an optional badge string.
    public static M3NavigationItem of(String id, String label, @Nullable WidgetSource icon, @Nullable String badge) {
        return new M3NavigationItem(id, label, icon, null, badge);
    }

    /// Creates a non-interactive section heading rendered inside an expanded navigation rail.
    public static M3NavigationItem section(String title) {
        Objects.requireNonNull(title, "title");
        return new M3NavigationItem(SECTION_PREFIX + title, title, null, null, null);
    }

    /// Returns whether this entry represents a section heading rather than a selectable destination.
    public boolean isSection() {
        return id.startsWith(SECTION_PREFIX);
    }
}
