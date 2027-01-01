package org.glavo.oruto.core.semantics;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable descriptor for an application-defined accessibility action exposed on a {@link SemanticNode}.
@NotNullByDefault
public record SemanticCustomAction(String id, String label) {
    /// Validates non-blank action identifier and accessible label.
    public SemanticCustomAction {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        if (id.isBlank()) throw new IllegalArgumentException("Custom action id must not be blank");
        if (label.isBlank()) throw new IllegalArgumentException("Custom action label must not be blank");
    }
}
