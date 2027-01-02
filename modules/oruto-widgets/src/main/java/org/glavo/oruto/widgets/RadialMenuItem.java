package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable sector entry displayed inside a {@link RadialMenu} or nested radial submenu.
@NotNullByDefault
public record RadialMenuItem(
        String id,
        String label,
        @Nullable StandardIcon icon,
        @Nullable String shortcutHint,
        boolean disabled,
        @Nullable Runnable onSelect,
        @Unmodifiable List<RadialMenuItem> submenu
) {
    /// Validates required fields and snapshots {@code submenu} into an immutable list.
    public RadialMenuItem {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(submenu, "submenu");
        if (id.isEmpty()) throw new IllegalArgumentException("RadialMenuItem id must not be empty");
        submenu = List.copyOf(submenu);
    }

    /// Creates an enabled leaf item with no icon or shortcut badge.
    public static RadialMenuItem of(String id, String label, @Nullable Runnable onSelect) {
        return new RadialMenuItem(id, label, null, null, false, onSelect, List.of());
    }

    /// Creates an enabled leaf item with an optional icon.
    public static RadialMenuItem of(String id, String label, @Nullable StandardIcon icon,
                                    @Nullable Runnable onSelect) {
        return new RadialMenuItem(id, label, icon, null, false, onSelect, List.of());
    }

    /// Creates an enabled leaf item with an optional icon and shortcut badge.
    public static RadialMenuItem of(String id, String label, @Nullable StandardIcon icon,
                                    @Nullable String shortcutHint, @Nullable Runnable onSelect) {
        return new RadialMenuItem(id, label, icon, shortcutHint, false, onSelect, List.of());
    }

    /// Creates a disabled leaf item that is skipped during keyboard and directional stepping.
    public static RadialMenuItem disabled(String id, String label, @Nullable StandardIcon icon) {
        return new RadialMenuItem(id, label, icon, null, true, null, List.of());
    }

    /// Creates an enabled submenu item that drills down into {@code children} when activated.
    public static RadialMenuItem submenu(String id, String label, @Nullable StandardIcon icon,
                                         List<RadialMenuItem> children) {
        Objects.requireNonNull(children, "children");
        if (children.size() < 2 || children.size() > 8) {
            throw new IllegalArgumentException("RadialMenu submenu requires 2..8 items, got " + children.size());
        }
        return new RadialMenuItem(id, label, icon, null, false, null, children);
    }

    /// Returns a copy with the requested disabled flag.
    public RadialMenuItem withDisabled(boolean disabled) {
        return new RadialMenuItem(id, label, icon, shortcutHint, disabled, onSelect, submenu);
    }

    /// Returns a copy with the supplied shortcut badge text.
    public RadialMenuItem withShortcutHint(@Nullable String shortcutHint) {
        return new RadialMenuItem(id, label, icon, shortcutHint, disabled, onSelect, submenu);
    }

    /// Returns a copy with the supplied icon.
    public RadialMenuItem withIcon(@Nullable StandardIcon icon) {
        return new RadialMenuItem(id, label, icon, shortcutHint, disabled, onSelect, submenu);
    }

    /// Reports whether activating this item opens a nested submenu ring.
    public boolean hasSubmenu() {
        return !submenu.isEmpty();
    }
}
