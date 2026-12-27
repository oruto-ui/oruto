package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.spi.dialog.FileTransferPayload;
import org.jetbrains.annotations.NotNullByDefault;

/// Receives local files dropped onto or images pasted into a [WasmCanvas].
@NotNullByDefault
@SuppressWarnings("exports")
public interface WasmFileDropListener {
    /// Invoked on the browser thread after a dropped or pasted file has been validated and read.
    void onFile(FileTransferPayload file, boolean pasted);

    /// Invoked on the browser thread when a dropped or pasted file exceeds limits or cannot be read.
    default void onRejected(String fileName) {}
}
