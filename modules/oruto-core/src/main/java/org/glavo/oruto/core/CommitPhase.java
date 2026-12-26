package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;

/// Ordered write barriers of one logical UI publication.
@SuppressWarnings("exports")
@NotNullByDefault
public enum CommitPhase {
    /// External mutations in a coalesced batch.
    EVENT_BATCH,
    /// Pull invalidated effects and advance active tickers.
    REACTIVE_PROPAGATION,
    /// Reconcile the retained tree top down.
    STRUCTURAL_RECONCILIATION,
    /// Resolve target and presented styles.
    STYLE_RESOLUTION,
    /// Measure and snap through the host hook.
    LAYOUT_AND_SNAP,
    /// Project geometry through the host hook.
    SCENE_PROJECTION,
    /// Make a finished snapshot observable.
    ATOMIC_PUBLISH,
    /// Dispatch effects into a subsequent batch.
    POST_COMMIT_EFFECTS,
    /// No commit in progress.
    IDLE
}
