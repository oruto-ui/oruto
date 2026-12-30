package org.glavo.oruto.spi.ime;

import org.jetbrains.annotations.NotNullByDefault;

/// A half-open UTF-16 range within the composition.
@NotNullByDefault
public record IMECompositionClause(int startUTF16, int endUTF16, boolean targetClause) {
    /// Rejects reversed ranges.
    public IMECompositionClause {
        if (startUTF16 < 0 || endUTF16 < startUTF16) throw new IllegalArgumentException("Clause range");
    }
}
