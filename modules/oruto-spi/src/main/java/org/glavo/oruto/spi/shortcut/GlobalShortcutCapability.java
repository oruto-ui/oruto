package org.glavo.oruto.spi.shortcut;

import org.jetbrains.annotations.*;
import java.util.concurrent.CompletableFuture;

/// Optional desktop-wide commands.
@NotNullByDefault
@SuppressWarnings("exports")
public interface GlobalShortcutCapability {
    /// Registers a platform-thread callback. Conflict or denial completes with null.
    CompletableFuture<@Nullable GlobalShortcutHandle> registerShortcut(GlobalShortcut shortcut, Runnable onTriggered);
}
