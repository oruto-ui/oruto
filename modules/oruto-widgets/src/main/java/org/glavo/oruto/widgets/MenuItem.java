package org.glavo.oruto.widgets;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.theme.ActionRole;
import org.jetbrains.annotations.Unmodifiable;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Menu entry with an optional structured {@link KeyboardAccelerator} and optional custom popup row builder.
/// A leaf without an action denotes a separator. Native OS menus fall back to {@link #label()}.
@NotNullByDefault
public record MenuItem(String label, boolean disabled, @Nullable Runnable action,
                       boolean checked, @Unmodifiable List<MenuItem> children, ActionRole role,
                       @Nullable KeyboardAccelerator accelerator,
                       @Nullable Supplier<? extends WidgetSource> contentBuilder) {
    /// Snapshots the submenu entries and validates the action role.
    public MenuItem {
        children = List.copyOf(children);
        Objects.requireNonNull(role, "role");
    }

    /// Retains the 7-argument constructor without custom popup content.
    public MenuItem(String label, boolean disabled, @Nullable Runnable action,
                    boolean checked, @Unmodifiable List<MenuItem> children, ActionRole role,
                    @Nullable KeyboardAccelerator accelerator) {
        this(label, disabled, action, checked, children, role, accelerator, null);
    }

    /// Creates a command with a persistent checkmark state.
    public static MenuItem checkbox(String label, @Nullable KeyboardAccelerator accelerator,
                                    boolean checked, Runnable action) {
        return new MenuItem(label, false, action, checked, List.of(), ActionRole.DEFAULT, accelerator, null);
    }

    /// Creates a command with a persistent checkmark state and no accelerator.
    public static MenuItem checkbox(String label, boolean checked, Runnable action) {
        return checkbox(label, null, checked, action);
    }

    /// Creates a nonempty command group.
    public static MenuItem submenu(String label, List<MenuItem> children) {
        if (children.isEmpty()) throw new IllegalArgumentException("Empty submenu");
        return new MenuItem(label, false, null, false, children, ActionRole.DEFAULT, null, null);
    }

    /// Creates an enabled command.
    public static MenuItem of(String label, Runnable action) {
        return new MenuItem(label, false, action, false, List.of(), ActionRole.DEFAULT, null, null);
    }

    /// Creates an enabled command with custom in-window popup row content; native menus fall back to {@code accessibleLabel}.
    public static MenuItem ofContent(String accessibleLabel,
                                     Supplier<? extends WidgetSource> content,
                                     Runnable action) {
        Objects.requireNonNull(accessibleLabel, "accessibleLabel");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(action, "action");
        return new MenuItem(accessibleLabel, false, action, false, List.of(), ActionRole.DEFAULT, null, content);
    }

    /// Creates an enabled command with custom in-window popup row content and a platform-formatted accelerator.
    public static MenuItem ofContent(String accessibleLabel,
                                     @Nullable KeyboardAccelerator accelerator,
                                     Supplier<? extends WidgetSource> content,
                                     Runnable action) {
        Objects.requireNonNull(accessibleLabel, "accessibleLabel");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(action, "action");
        return new MenuItem(accessibleLabel, false, action, false, List.of(), ActionRole.DEFAULT, accelerator, content);
    }

    /// Creates a disabled leaf command.
    public static MenuItem disabled(String label) {
        return new MenuItem(label, true, () -> {}, false, List.of(), ActionRole.DEFAULT, null, null);
    }

    /// Creates an enabled command with a platform-formatted structured accelerator.
    public static MenuItem of(String label, KeyboardAccelerator accelerator, Runnable action) {
        Objects.requireNonNull(accelerator, "accelerator");
        return new MenuItem(label, false, action, false, List.of(), ActionRole.DEFAULT, accelerator, null);
    }

    /// Creates a destructive command rendered with destructive emphasis.
    public static MenuItem destructive(String label, Runnable action) {
        return new MenuItem(label, false, action, false, List.of(), ActionRole.DESTRUCTIVE, null, null);
    }

    /// Creates a destructive command with a platform-formatted structured accelerator.
    public static MenuItem destructive(String label, @Nullable KeyboardAccelerator accelerator, Runnable action) {
        return new MenuItem(label, false, action, false, List.of(), ActionRole.DESTRUCTIVE, accelerator, null);
    }

    /// Creates a point-in-time {@link MenuItem} snapshot of a {@link UIAction}.
    public static MenuItem of(UIAction action) {
        return Objects.requireNonNull(action, "action").toMenuItem();
    }

    /// Returns a copy of this item with the supplied {@link ActionRole}.
    public MenuItem withRole(ActionRole role) {
        Objects.requireNonNull(role, "role");
        return this.role == role ? this
                : new MenuItem(label, disabled, action, checked, children, role, accelerator, contentBuilder);
    }

    /// Returns a copy of this item with the supplied structured {@link KeyboardAccelerator}.
    public MenuItem withAccelerator(@Nullable KeyboardAccelerator accelerator) {
        return Objects.equals(this.accelerator, accelerator) ? this
                : new MenuItem(label, disabled, action, checked, children, role, accelerator, contentBuilder);
    }

    /// Returns a copy of this item with the supplied custom popup row content builder.
    public MenuItem withContent(@Nullable Supplier<? extends WidgetSource> content) {
        return Objects.equals(this.contentBuilder, content) ? this
                : new MenuItem(label, disabled, action, checked, children, role, accelerator, content);
    }

    /// Separates command groups without introducing a focus stop.
    public static MenuItem separator() {
        return new MenuItem("", true, null, false, List.of(), ActionRole.DEFAULT, null, null);
    }
}
