package org.glavo.oruto.core.style;

import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// One matching rule or inherited/default candidate participating in a property's style cascade.
@NotNullByDefault
public record StyleCandidateTrace(
        /// Cascade origin of this candidate declaration.
        StyleOrigin origin,
        /// Pseudo-state flags required by this candidate rule (empty for unconditional, inherited, or default).
        @Unmodifiable Set<PseudoState> matchedPseudoStates,
        /// Numeric precedence rank matching {@link StyleResolver}'s rule selection order.
        int priority,
        /// Whether this candidate is backed by a reactive binding expression.
        boolean dynamic,
        /// Whether this candidate won the cascade for its property.
        boolean winning,
        /// Readable summary of the candidate's value without subscribing to reactive bindings.
        String valueSummary) {
    /// Validates required fields and snapshots matched pseudo-states immutably.
    public StyleCandidateTrace {
        Objects.requireNonNull(origin, "origin");
        matchedPseudoStates = Set.copyOf(matchedPseudoStates);
        Objects.requireNonNull(valueSummary, "valueSummary");
    }
}
