package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Base exception for font data errors.
@SuppressWarnings("exports")
@NotNullByDefault
public class FontException extends RuntimeException {
    /// Describes the failing font structure.
    public FontException(String message) {
        super(message);
    }
}
