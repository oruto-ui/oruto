package org.glavo.oruto.core.semantics;

import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Handles a standard semantic action dispatched to a mounted widget or sub-part.
@FunctionalInterface
@NotNullByDefault
public interface SemanticActionHandler {
    /// Executes the action and returns {@code true} if handled.
    boolean perform(@Nullable PartId part, @Nullable Object argument);
}
