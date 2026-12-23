package cloud.oruto.spi.clipboard;

import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;

/// Optional platform clipboard service.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ClipboardCapability {
    /// Publishes a snapshot on the platform thread, replacing previous contents.
    void write(DataTransfer data);

    /// Reads available formats without blocking the caller.
    CompletableFuture<DataTransfer> readAsync();

    /// Checks availability without requesting any delayed data.
    boolean hasFormat(String mimeType);
}
