package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Host-facing logical commit API, independent of display refresh.
@NotNullByDefault
public interface CommitScheduler {
    /// Phase currently running on the writer.
    CommitPhase currentPhase();

    /// Version of the last successful publication.
    long commitVersion();

    /// Independent physical surface identity.
    long surfaceGeneration();

    /// Whether another logical commit or animation sample is needed.
    boolean hasPendingWork();

    /// Coalesces input changes on the UI writer.
    void runEventBatch(Runnable batch);

    /// Enqueues a callback after successful publication.
    void scheduleAfterCommit(Runnable hook);

    /// Schedules low-priority writer work to run after any urgent work in the current frame
    /// has been committed and presented, or immediately on the next commit when otherwise idle.
    default void scheduleDeferred(Runnable action) {
        scheduleAfterCommit(action);
    }

    /// Returns null when idle. A failed recovery retains the prior snapshot.
    @Nullable CommitSnapshot commitFrame(long frameTimeNanos);

    /// Replaces the measurement hook.
    void setLayoutHook(LayoutPhaseHook hook);

    /// Replaces the projection hook.
    void setProjectionHook(ProjectionPhaseHook hook);
}
