package org.glavo.oruto.spi.ime;

import org.jetbrains.annotations.NotNullByDefault;

/// Composition lifecycle.
@NotNullByDefault
public enum ImeEventKind {
    /// Begins a provisional edit.
    START_COMPOSITION,
    /// Replaces the provisional string and its clauses.
    UPDATE_PREEDIT,
    /// Applies a confirmed replacement.
    COMMIT,
    /// Discards provisional text.
    CANCEL
}
