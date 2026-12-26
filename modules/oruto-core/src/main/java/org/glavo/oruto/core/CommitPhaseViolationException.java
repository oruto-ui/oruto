package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;

/// A mutation or synchronous re-entry violated the current commit phase.
@SuppressWarnings("exports")
@NotNullByDefault
public final class CommitPhaseViolationException extends IllegalStateException {
    /// Phase that rejected the action.
    private final CommitPhase phase;

    /// Includes the prohibited operation in the diagnostic.
    public CommitPhaseViolationException(CommitPhase phase, String reason) {
        super(phase + " - " + reason);
        this.phase = phase;
    }

    /// Phase active at the violation.
    public CommitPhase phase() {
        return phase;
    }
}
