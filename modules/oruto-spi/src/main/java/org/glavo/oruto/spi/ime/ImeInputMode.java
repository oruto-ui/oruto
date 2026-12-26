package org.glavo.oruto.spi.ime;

import org.jetbrains.annotations.NotNullByDefault;

/// Requested input purpose.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ImeInputMode {
    /// Ordinary editable text.
    TEXT,
    /// Secure entry without composition or personalized learning.
    PASSWORD,
    /// Numbers and decimal separators.
    NUMERIC,
    /// Search terms.
    SEARCH,
    /// Web addresses.
    URL,
    /// Email addresses.
    EMAIL
}
