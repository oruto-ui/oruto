package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// A decode operation was cancelled.
@SuppressWarnings("exports")
@NotNullByDefault
public class ImageDecodeCancelledException extends ImageException {
    /// Describes the failed operation.
    public ImageDecodeCancelledException(String message) {
        super(message);
    }
}
