package org.glavo.oruto.core.style;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// On-demand cascade diagnostic snapshot for a single {@link StyleKey} at a widget or control part.
@NotNullByDefault
public record StylePropertyTrace(
        /// Typed style property identity.
        StyleKey<?> key,
        /// Readable reflection-free diagnostic name for {@link #key()}.
        String keyName,
        /// Formatted resolved target value from the winning candidate.
        String resolvedValue,
        /// Formatted currently presented value (may differ while a transition is animating).
        String presentedValue,
        /// Whether a UI-thread or offloaded composition transition is currently active for this key.
        boolean animating,
        /// Origin of the winning candidate declaration.
        StyleOrigin winningOrigin,
        /// Matching candidates ordered from highest precedence (winner first) down to lowest.
        @Unmodifiable List<StyleCandidateTrace> candidates) {
    /// Validates required fields and snapshots the candidate list immutably.
    public StylePropertyTrace {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(keyName, "keyName");
        Objects.requireNonNull(resolvedValue, "resolvedValue");
        Objects.requireNonNull(presentedValue, "presentedValue");
        Objects.requireNonNull(winningOrigin, "winningOrigin");
        candidates = List.copyOf(candidates);
    }
}
