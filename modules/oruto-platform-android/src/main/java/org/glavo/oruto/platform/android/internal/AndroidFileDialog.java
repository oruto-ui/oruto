package org.glavo.oruto.platform.android.internal;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Delegates file selection to Android's Storage Access Framework via [AndroidHostBridge].
@NotNullByDefault
public final class AndroidFileDialog implements FileDialogCapability {
    /// Outgoing SAF launcher bridge.
    private final AndroidHostBridge bridge;

    /// Creates a file dialog adapter backed by [bridge].
    public AndroidFileDialog(AndroidHostBridge bridge) {
        this.bridge = bridge;
    }

    /// Opens the requested document picker or save dialog asynchronously.
    @Override
    public CompletableFuture<@Unmodifiable List<Path>> showFileDialog(@Nullable WindowSurface owner,
                                                                      FileDialogRequest request) {
        Objects.requireNonNull(request);
        return bridge.openFileDialog(request).thenApply(List::copyOf);
    }
}
