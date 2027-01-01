package org.glavo.oruto.core.semantics;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Argument payload for {@link SemanticAction#CUSTOM} identifying a custom action and optional value.
@NotNullByDefault
public record SemanticCustomActionRequest(String id, @Nullable Object argument) {
    /// Validates non-blank custom action identifier.
    public SemanticCustomActionRequest {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) throw new IllegalArgumentException("Custom action id must not be blank");
    }
}
