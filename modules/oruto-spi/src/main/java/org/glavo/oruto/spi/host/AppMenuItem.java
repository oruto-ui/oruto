package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.*;
import java.util.List;
import java.util.Objects;

/// A command, separator or nested application menu.
@NotNullByDefault
public record AppMenuItem(String id, String label, String shortcut, boolean disabled, boolean checked,
                          boolean separator, @Unmodifiable List<AppMenuItem> children, AppMenuRole role) {
    /// Snapshots the menu tree and validates the relocation role.
    public AppMenuItem {
        children = List.copyOf(children);
        Objects.requireNonNull(role, "role");
    }

    /// Creates a menu entry with {@link AppMenuRole#NONE}.
    public AppMenuItem(String id, String label, String shortcut, boolean disabled, boolean checked,
                       boolean separator, @Unmodifiable List<AppMenuItem> children) {
        this(id, label, shortcut, disabled, checked, separator, children, AppMenuRole.NONE);
    }

    /// Returns a copy carrying {@code role}.
    public AppMenuItem withRole(AppMenuRole role) {
        Objects.requireNonNull(role, "role");
        return this.role == role ? this
                : new AppMenuItem(id, label, shortcut, disabled, checked, separator, children, role);
    }
}
