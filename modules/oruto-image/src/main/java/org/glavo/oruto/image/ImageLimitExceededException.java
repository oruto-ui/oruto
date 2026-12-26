package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Image dimensions or storage exceed a limit.
@SuppressWarnings("exports")
@NotNullByDefault
public class ImageLimitExceededException extends ImageException {
    /// Describes the failed operation.
    public ImageLimitExceededException(String message) {
        super(message);
    }
}
