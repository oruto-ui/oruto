package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.*;
import java.util.List;
import java.util.function.Consumer;

/// Replaces application commands on the host event thread.
@NotNullByDefault
@SuppressWarnings("exports")
public interface AppMenuCapability {
    /// Installs menus and dispatches the selected leaf's stable id.
    void setApplicationMenu(@Unmodifiable List<AppMenu> menus, Consumer<String> onItemTriggered);

    /// Restores the host's original menu and releases callbacks.
    void clearApplicationMenu();
}
