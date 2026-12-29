package org.glavo.oruto.spi.tray;

import org.jetbrains.annotations.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// A command, separator or submenu in a system tray menu.
@NotNullByDefault
public sealed interface TrayMenuItem {
    /// A null check state denotes a plain command.
    @NotNullByDefault
    record Action(String id, String label, boolean enabled, @Nullable Boolean checked,
                  Runnable onAction) implements TrayMenuItem {
        /// Commands require stable identifiers and visible labels.
        public Action {
            if (id.isBlank() || label.isBlank()) throw new IllegalArgumentException("Blank command");
            Objects.requireNonNull(onAction);
        }
    }

    /// Nested menu. Hosts with flat menus retain child commands in display order.
    @NotNullByDefault
    record Submenu(String label, @Unmodifiable List<TrayMenuItem> items) implements TrayMenuItem {
        /// Requires a visible label and takes a snapshot of the children.
        public Submenu {
            if (label.isBlank()) throw new IllegalArgumentException("Blank submenu label");
            items = List.copyOf(items);
        }
    }

    /// Retains commands and separators for backends with flat native menus.
    static @Unmodifiable List<TrayMenuItem> flattened(@Unmodifiable List<TrayMenuItem> items) {
        var result = new ArrayList<TrayMenuItem>();
        for (var item : items) {
            if (item instanceof Submenu submenu) result.addAll(flattened(submenu.items()));
            else result.add(item);
        }
        return List.copyOf(result);
    }

    /// Native menu divider.
    @NotNullByDefault
    record Separator() implements TrayMenuItem {}
}
