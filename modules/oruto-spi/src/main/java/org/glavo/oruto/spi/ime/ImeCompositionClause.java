package org.glavo.oruto.spi.ime;

import org.jetbrains.annotations.NotNullByDefault;

/// A half-open UTF-16 range within the composition.
@SuppressWarnings("exports")
@NotNullByDefault
public record ImeCompositionClause(int startUtf16, int endUtf16, boolean targetClause) {
    /// Rejects reversed ranges.
    public ImeCompositionClause {
        if (startUtf16 < 0 || endUtf16 < startUtf16) throw new IllegalArgumentException("Clause range");
    }
}
