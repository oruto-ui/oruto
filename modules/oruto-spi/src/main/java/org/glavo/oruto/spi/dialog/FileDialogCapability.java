package org.glavo.oruto.spi.dialog;

import org.glavo.oruto.spi.surface.WindowSurface;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Asynchronous host file selection.
@NotNullByDefault
public interface FileDialogCapability {
    /// Returns an empty list on cancellation. Web hosts may return temporary staging paths.
    CompletableFuture<@Unmodifiable List<Path>> showFileDialog(@Nullable WindowSurface owner,
                                                              FileDialogRequest request);
}
