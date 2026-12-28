package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// A malformed or truncated font structure.
@NotNullByDefault
public final class CorruptFontException extends FontException {
    /// Describes the failing font structure.
    public CorruptFontException(String message) {
        super(message);
    }
}
