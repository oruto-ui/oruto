package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import java.util.List;

/// A top-level menu and its command tree.
@NotNullByDefault
@SuppressWarnings("exports")
public record MenuBarMenu(String title, @Unmodifiable List<MenuItem> items) {
    /// Snapshots the ordered commands.
    public MenuBarMenu { items = List.copyOf(items); }
}
