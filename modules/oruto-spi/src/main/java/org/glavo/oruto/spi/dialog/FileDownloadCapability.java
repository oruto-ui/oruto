package org.glavo.oruto.spi.dialog;

import java.nio.file.Path;
import org.jetbrains.annotations.NotNullByDefault;

/// Optional download handoff for hosts with staged save destinations.
@NotNullByDefault
public interface FileDownloadCapability {
    /// Sends a completed save to the client that requested its staging path.
    void download(Path stagedFile);
}
