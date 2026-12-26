package org.glavo.oruto.image;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Incremental progress with optional metadata and caller-owned frame.
@SuppressWarnings("exports")
@NotNullByDefault
public record DecodeStepResult(DecodeStepKind kind, int decodedRows, int passIndex, boolean roughPass,
                               @Nullable ImageHeader header, @Nullable ImageFrame frame) {
    /// Checks required values.
    public DecodeStepResult {
        Objects.requireNonNull(kind);
    }
}
