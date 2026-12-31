package org.glavo.oruto.widgets.document;

import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Result produced by executing a {@link DocumentTransaction}.
@NotNullByDefault
public record DocumentMutationResult(
        RichDocument document,
        DocumentSelection selection,
        @Unmodifiable Set<DocumentNodeId> dirtyBlockIds,
        String label,
        int mergeId
) {
    /// Validates non-null components and copies dirty IDs defensively.
    public DocumentMutationResult {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(selection, "selection");
        dirtyBlockIds = Set.copyOf(Objects.requireNonNull(dirtyBlockIds, "dirtyBlockIds"));
        Objects.requireNonNull(label, "label");
    }
}
