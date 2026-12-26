package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// A font format outside the supported subset.
@SuppressWarnings("exports")
@NotNullByDefault
public final class UnsupportedFontException extends FontException {
    /// Describes the failing font structure.
    public UnsupportedFontException(String message) {
        super(message);
    }
}
