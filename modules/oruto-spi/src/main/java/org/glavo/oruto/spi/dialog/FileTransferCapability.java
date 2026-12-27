package org.glavo.oruto.spi.dialog;

import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Path-independent asynchronous file open and save capability.
@NotNullByDefault
@SuppressWarnings("exports")
public interface FileTransferCapability {
    /// Selects one file and reads its contents, completing with null if cancelled.
    /// Completes exceptionally if the file exceeds [FileOpenRequest#maxBytes()] or cannot be read.
    CompletableFuture<@Nullable FileTransferPayload> openFile(@Nullable WindowSurface owner,
                                                              FileOpenRequest request);

    /// Saves or downloads the supplied bytes, completing with the chosen file name or null if cancelled.
    CompletableFuture<@Nullable String> saveFile(@Nullable WindowSurface owner,
                                                 FileSaveRequest request, byte[] data);
}
