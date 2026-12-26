package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// No codec supports the requested encoding.
@SuppressWarnings("exports")
@NotNullByDefault
public class UnsupportedImageFormatException extends ImageException {
    /// Describes the failed operation.
    public UnsupportedImageFormatException(String message) {
        super(message);
    }
}
