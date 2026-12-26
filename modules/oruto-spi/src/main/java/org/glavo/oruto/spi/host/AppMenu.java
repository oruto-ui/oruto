package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.*;
import java.util.List;

/// An application menu with ordered commands.
@NotNullByDefault
@SuppressWarnings("exports")
public record AppMenu(String title, @Unmodifiable List<AppMenuItem> items) {
    /// Snapshots the menu tree.
    public AppMenu { items = List.copyOf(items); }
}
