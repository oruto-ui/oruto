package org.glavo.oruto.core.semantics;

import org.glavo.oruto.core.MountId;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A command directed to a specific published binding. The host supplies the caller role.
@SuppressWarnings("exports")
@NotNullByDefault
public record SemanticActionRequest(long targetSemanticId, MountId expectedMountId, SemanticAction action,
                                    @Nullable Object argument, CallerRole caller) {
    /// Accepts a null argument for parameterless actions.
    public SemanticActionRequest {
        Objects.requireNonNull(expectedMountId);
        Objects.requireNonNull(action);
        Objects.requireNonNull(caller);
    }
}
