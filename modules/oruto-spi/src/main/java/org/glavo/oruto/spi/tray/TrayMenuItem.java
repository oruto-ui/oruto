package org.glavo.oruto.spi.tray;

import org.jetbrains.annotations.*;
import java.util.Objects;

/// Flat system tray menu entry.
@NotNullByDefault
@SuppressWarnings("exports")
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

    /// Native menu divider.
    @NotNullByDefault
    record Separator() implements TrayMenuItem {}
}
