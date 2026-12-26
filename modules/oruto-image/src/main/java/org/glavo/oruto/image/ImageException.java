package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Base failure for image operations.
@SuppressWarnings("exports")
@NotNullByDefault
public class ImageException extends RuntimeException {
    /// Describes the failed operation.
    public ImageException(String message) {
        super(message);
    }
}
