package org.glavo.oruto.spi.ime;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Atomic edit. Replacement -1/-1 selects the current selection. Selection offsets are relative to text.
@NotNullByDefault
public record IMEEvent(IMEEventKind kind, String text, int replaceStartUTF16, int replaceEndUTF16,
                       @Unmodifiable List<IMECompositionClause> clauses, int selectionStartUTF16, int selectionEndUTF16) {
    /// Snapshots the composition and validates text offsets.
    public IMEEvent {
        Objects.requireNonNull(kind);
        clauses = List.copyOf(clauses);
        if (replaceStartUTF16 < -1 || replaceEndUTF16 < replaceStartUTF16
                || (replaceStartUTF16 == -1 && replaceEndUTF16 != -1)
                || selectionStartUTF16 < 0 || selectionEndUTF16 < selectionStartUTF16 || selectionEndUTF16 > text.length())
            throw new IllegalArgumentException("IME range");
        for (var clause : clauses) {
            if (clause.endUTF16() > text.length()) throw new IllegalArgumentException("Clause exceeds text");
        }
    }
}
