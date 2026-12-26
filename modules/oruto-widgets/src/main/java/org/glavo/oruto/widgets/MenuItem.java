package org.glavo.oruto.widgets;
import java.util.List;
import org.jetbrains.annotations.Unmodifiable;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Menu entry with an optional visible keyboard hint. A leaf without an action denotes a separator.
@NotNullByDefault
@SuppressWarnings("exports")
public record MenuItem(String label, String shortcut, boolean disabled, @Nullable Runnable action,
                       boolean checked, @Unmodifiable List<MenuItem> children) {
    /// Snapshots the submenu entries.
    public MenuItem { children = List.copyOf(children); }

    /// Creates an unchecked leaf or a separator.
    public MenuItem(String label, String shortcut, boolean disabled, @Nullable Runnable action) {
        this(label, shortcut, disabled, action, false, List.of());
    }

    /// Creates a command with a persistent checkmark state.
    public static MenuItem checkbox(String label, String shortcut, boolean checked, Runnable action) {
        return new MenuItem(label, shortcut, false, action, checked, List.of());
    }

    /// Creates a nonempty command group.
    public static MenuItem submenu(String label, List<MenuItem> children) {
        if (children.isEmpty()) throw new IllegalArgumentException("Empty submenu");
        return new MenuItem(label, "", false, null, false, children);
    }

    /// Creates an enabled command.
    public static MenuItem of(String label, Runnable action) {
        return new MenuItem(label, "", false, action);
    }

    /// Separates command groups without introducing a focus stop.
    public static MenuItem separator() {
        return new MenuItem("", "", true, null);
    }
}
