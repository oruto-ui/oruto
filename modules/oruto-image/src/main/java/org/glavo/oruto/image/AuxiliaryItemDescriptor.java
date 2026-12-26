package org.glavo.oruto.image;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A byte range in the source with an optional label and timestamp (-1 if unknown).
@SuppressWarnings("exports")
@NotNullByDefault
public record AuxiliaryItemDescriptor(AuxiliaryKind kind, String mimeType, long byteOffset, long byteLength,
                                      long presentationTimestampNanos, @Nullable String label) {
    /// Checks required values.
    public AuxiliaryItemDescriptor {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(mimeType);
        if (byteOffset < 0 || byteLength < 0 || presentationTimestampNanos < -1) {
            throw new IllegalArgumentException("Invalid auxiliary item");
        }
    }
}
