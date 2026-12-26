package org.glavo.oruto.core.semantics;

import org.jetbrains.annotations.NotNullByDefault;

/// Stable application-assigned command identity, independent of menu visibility.
@SuppressWarnings("exports")
@NotNullByDefault
public record CommandId(String value) {
    /// Rejects blank identifiers.
    public CommandId {
        if (value.isBlank()) throw new IllegalArgumentException("Empty command identifier");
    }
}
