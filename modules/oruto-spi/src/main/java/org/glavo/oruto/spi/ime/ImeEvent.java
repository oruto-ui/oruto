package org.glavo.oruto.spi.ime;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Atomic edit. Replacement -1/-1 selects the current selection. Selection offsets are relative to text.
@SuppressWarnings("exports")
@NotNullByDefault
public record ImeEvent(ImeEventKind kind, String text, int replaceStartUtf16, int replaceEndUtf16,
                       @Unmodifiable List<ImeCompositionClause> clauses, int selectionStartUtf16, int selectionEndUtf16) {
    /// Snapshots the composition and validates text offsets.
    public ImeEvent {
        Objects.requireNonNull(kind);
        clauses = List.copyOf(clauses);
        if (replaceStartUtf16 < -1 || replaceEndUtf16 < replaceStartUtf16
                || (replaceStartUtf16 == -1 && replaceEndUtf16 != -1)
                || selectionStartUtf16 < 0 || selectionEndUtf16 < selectionStartUtf16 || selectionEndUtf16 > text.length())
            throw new IllegalArgumentException("IME range");
        for (var clause : clauses) {
            if (clause.endUtf16() > text.length()) throw new IllegalArgumentException("Clause exceeds text");
        }
    }
}
