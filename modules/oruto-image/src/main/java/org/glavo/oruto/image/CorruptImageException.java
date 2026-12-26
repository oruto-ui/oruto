package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Malformed or incomplete encoded data.
@SuppressWarnings("exports")
@NotNullByDefault
public class CorruptImageException extends ImageException {
    /// Describes the failed operation.
    public CorruptImageException(String message) {
        super(message);
    }
}
