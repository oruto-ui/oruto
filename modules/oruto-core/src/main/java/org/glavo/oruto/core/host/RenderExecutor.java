package org.glavo.oruto.core.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Presentation scheduling policy. A shared pool must outlive all its surfaces.
@SuppressWarnings("exports")
@NotNullByDefault
public abstract sealed class RenderExecutor permits RenderExecutor.Local, SharedRenderPool {
    /// Synchronous policy shared by all platform threads.
    private static final RenderExecutor INLINE = new Local();
    /// Policy allocating a private worker per surface.
    private static final RenderExecutor DEDICATED = new Local();

    /// Only built-in policies participate in frame scheduling.
    RenderExecutor() {}

    /// Presents immediately on the calling platform thread.
    public static RenderExecutor inline() { return INLINE; }

    /// Parks one platform thread per surface between presentations.
    public static RenderExecutor dedicatedThread() { return DEDICATED; }

    /// Creates a caller-owned pool with at most the specified number of rendering threads.
    public static SharedRenderPool sharedPool(int threads) { return new SharedRenderPool(threads); }

    /// Adapts the original per-window threading policy.
    public static RenderExecutor fromMode(RenderThreadingMode mode) {
        return switch (mode) {
            case INLINE -> INLINE;
            case DEDICATED_RENDER_THREAD -> DEDICATED;
        };
    }

    /// Whether the UI drives composition ticks.
    final boolean isInline() { return this == INLINE; }

    /// Whether each surface needs a private worker.
    final boolean usesDedicatedThread() { return this == DEDICATED; }

    /// Submits a bounded turn to a shared pool.
    void execute(Runnable step) { throw new UnsupportedOperationException(); }

    /// Arms a single wakeup and returns its cancellation action.
    Runnable scheduleAfter(long delayNanos, Runnable wakeup) { throw new UnsupportedOperationException(); }

    /// Policies whose scheduling is local to a surface.
    @NotNullByDefault
    static final class Local extends RenderExecutor {
        /// Constructed only for the two singleton policies.
        private Local() {}
    }
}
