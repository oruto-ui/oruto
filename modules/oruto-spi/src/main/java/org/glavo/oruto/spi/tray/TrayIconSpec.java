package org.glavo.oruto.spi.tray;

import org.jetbrains.annotations.*;
import java.util.*;

/// Initial icon state. Callbacks run on the platform thread.
@NotNullByDefault
@SuppressWarnings("exports")
public record TrayIconSpec(String id, String tooltip, TrayIconImage icon, @Unmodifiable List<TrayMenuItem> menu,
                           @Nullable Runnable onPrimaryClick) {
    /// Snapshots the initial menu.
    public TrayIconSpec {
        if (id.isBlank()) throw new IllegalArgumentException("Blank icon ID");
        Objects.requireNonNull(tooltip);
        Objects.requireNonNull(icon);
        menu = List.copyOf(menu);
    }
}
