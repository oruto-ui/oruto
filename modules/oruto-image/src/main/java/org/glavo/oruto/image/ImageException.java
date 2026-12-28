package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Base failure for image operations.
@NotNullByDefault
public class ImageException extends RuntimeException {
    /// Describes the failed operation.
    public ImageException(String message) {
        super(message);
    }
}
