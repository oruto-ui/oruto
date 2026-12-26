package org.glavo.oruto.spi.output;

import org.jetbrains.annotations.*;

/// ServiceLoader factory for an optional output protocol.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SharedTextureOutputProvider {
    /// Stable protocol identifier.
    String id();
    /// Side-effect-free OS and ABI check.
    boolean isAvailable();
    /// Required export namespace.
    SharedTextureHandleKind handleKind();
    /// Opens a named registration.
    SharedTextureSender createSender(String senderName);
}
