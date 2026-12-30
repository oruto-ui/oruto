package org.glavo.oruto.spi.clipboard;

import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional Linux X11/Wayland primary selection (middle-click paste) distinct from the regular clipboard.
@NotNullByDefault
public interface PrimarySelectionCapability {
    /// Publishes plain UTF-8 text to the primary selection without modifying the regular clipboard.
    void writePrimary(String text);

    /// Asynchronously reads the current primary selection text, returning {@code null} if empty or unavailable.
    CompletableFuture<@Nullable String> readPrimaryAsync();
}
