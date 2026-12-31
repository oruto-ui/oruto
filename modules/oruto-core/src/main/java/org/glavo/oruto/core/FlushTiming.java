package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;

/// Commit phase in which a reactive effect or watch executes.
@NotNullByDefault
public enum FlushTiming {
    /// Runs during Phase 2 ({@link CommitPhase#REACTIVE_PROPAGATION}), prior to layout and projection.
    REACTIVE,
    /// Runs during Phase 8 ({@link CommitPhase#POST_COMMIT_EFFECTS}), after layout and projection.
    /// Safe for reading laid-out bounds or scroll geometry and performing signal or controller mutations.
    POST_COMMIT
}
