package org.glavo.oruto.core.semantics;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Changes relative to the preceding publication. A zero root denotes an empty tree.
@SuppressWarnings("exports")
@NotNullByDefault
public record SemanticTreePatch(long commitVersion, long rootId, @Unmodifiable List<SemanticNode> upserted,
                                @Unmodifiable List<Long> removedIds) {
    /// Freezes both collections for safe retention outside dispatch.
    public SemanticTreePatch {
        upserted = List.copyOf(upserted);
        removedIds = List.copyOf(removedIds);
    }
}
