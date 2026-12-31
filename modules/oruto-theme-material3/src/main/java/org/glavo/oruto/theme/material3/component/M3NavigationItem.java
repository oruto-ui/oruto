package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable destination descriptor shared by `M3NavigationBarWidget`, `M3NavigationRailWidget`, and `M3NavigationDrawerWidget`.
@NotNullByDefault
public record M3NavigationItem(
        String id,
        String label,
        @Nullable WidgetSource icon,
        @Nullable WidgetSource selectedIcon,
        @Nullable String badge) {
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
}
