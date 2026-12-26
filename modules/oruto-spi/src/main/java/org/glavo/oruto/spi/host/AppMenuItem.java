package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.*;
import java.util.List;

/// A command, separator or nested application menu.
@NotNullByDefault
@SuppressWarnings("exports")
public record AppMenuItem(String id, String label, String shortcut, boolean disabled, boolean checked,
                          boolean separator, @Unmodifiable List<AppMenuItem> children) {
    /// Snapshots the menu tree.
    public AppMenuItem { children = List.copyOf(children); }
}
