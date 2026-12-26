package org.glavo.oruto.spi.shortcut;

import org.jetbrains.annotations.*;
/// A platform-thread registration scoped to its host.
@NotNullByDefault
public interface GlobalShortcutHandle extends AutoCloseable {
    /// Requested shortcut.
    GlobalShortcut shortcut();
    /// Whether the registration remains live.
    boolean isActive();
    /// Unregisters once.
    @Override void close();
}
