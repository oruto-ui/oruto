package org.glavo.oruto.widgets;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.theme.ActionRole;
import org.jetbrains.annotations.Unmodifiable;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Menu entry with an optional visible keyboard hint or structured accelerator.
/// A leaf without an action denotes a separator.
@NotNullByDefault
public record MenuItem(String label, String shortcut, boolean disabled, @Nullable Runnable action,
                       boolean checked, @Unmodifiable List<MenuItem> children, ActionRole role,
                       @Nullable KeyboardAccelerator accelerator) {
    /// Snapshots the submenu entries and validates the action role.
    public MenuItem {
        children = List.copyOf(children);
        Objects.requireNonNull(role, "role");
    }

    /// Creates a menu entry without a structured accelerator.
    public MenuItem(String label, String shortcut, boolean disabled, @Nullable Runnable action,
                    boolean checked, @Unmodifiable List<MenuItem> children, ActionRole role) {
        this(label, shortcut, disabled, action, checked, children, role, null);
    }

    /// Creates a menu entry with {@link ActionRole#DEFAULT}.
    public MenuItem(String label, String shortcut, boolean disabled, @Nullable Runnable action,
                    boolean checked, @Unmodifiable List<MenuItem> children) {
        this(label, shortcut, disabled, action, checked, children, ActionRole.DEFAULT, null);
    }

    /// Creates an unchecked leaf or a separator.
    public MenuItem(String label, String shortcut, boolean disabled, @Nullable Runnable action) {
        this(label, shortcut, disabled, action, false, List.of(), ActionRole.DEFAULT, null);
    }

    /// Creates a command with a persistent checkmark state.
    public static MenuItem checkbox(String label, String shortcut, boolean checked, Runnable action) {
        return new MenuItem(label, shortcut, false, action, checked, List.of(), ActionRole.DEFAULT, null);
    }

    /// Creates a nonempty command group.
    public static MenuItem submenu(String label, List<MenuItem> children) {
        if (children.isEmpty()) throw new IllegalArgumentException("Empty submenu");
        return new MenuItem(label, "", false, null, false, children, ActionRole.DEFAULT, null);
    }

    /// Creates an enabled command.
    public static MenuItem of(String label, Runnable action) {
        return new MenuItem(label, "", false, action);
    }

    /// Creates an enabled command with a platform-formatted structured accelerator.
    public static MenuItem of(String label, KeyboardAccelerator accelerator, Runnable action) {
        Objects.requireNonNull(accelerator, "accelerator");
        return new MenuItem(label, "", false, action, false, List.of(), ActionRole.DEFAULT, accelerator);
    }

    /// Creates a destructive command rendered with destructive emphasis.
    public static MenuItem destructive(String label, Runnable action) {
        return new MenuItem(label, "", false, action, false, List.of(), ActionRole.DESTRUCTIVE, null);
    }

    /// Creates a destructive command with a visible keyboard shortcut hint.
    public static MenuItem destructive(String label, String shortcut, Runnable action) {
        return new MenuItem(label, shortcut, false, action, false, List.of(), ActionRole.DESTRUCTIVE, null);
    }

    /// Snapshots a first-class observable {@link UIAction} into a menu entry.
    public static MenuItem of(UIAction action) {
        return Objects.requireNonNull(action, "action").toMenuItem();
    }

    /// Returns a copy of this item with the supplied {@link ActionRole}.
    public MenuItem withRole(ActionRole role) {
        Objects.requireNonNull(role, "role");
        return this.role == role ? this : new MenuItem(label, shortcut, disabled, action, checked, children, role, accelerator);
    }

    /// Returns a copy of this item with the supplied structured {@link KeyboardAccelerator}.
    public MenuItem withAccelerator(@Nullable KeyboardAccelerator accelerator) {
        return Objects.equals(this.accelerator, accelerator) ? this
                : new MenuItem(label, shortcut, disabled, action, checked, children, role, accelerator);
    }

    /// Separates command groups without introducing a focus stop.
    public static MenuItem separator() {
        return new MenuItem("", "", true, null);
    }
}
