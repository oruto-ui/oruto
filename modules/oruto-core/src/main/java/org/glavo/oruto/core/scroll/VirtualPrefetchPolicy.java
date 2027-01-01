package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Direction-aware, velocity-weighted, idle-budgeted prefetch configuration for virtual viewports.
@NotNullByDefault
public record VirtualPrefetchPolicy(
        boolean enabled,
        float forwardExtentDp,
        float trailingExtentDp,
        float velocityLookaheadSeconds,
        float maxForwardExtentDp,
        int idleBudgetPerFrame
) {
    /// Disables directional idle prefetch, preserving legacy symmetric {@code overscan} behavior.
    public static final VirtualPrefetchPolicy DISABLED =
            new VirtualPrefetchPolicy(false, 0f, 0f, 0f, 0f, 0);

    /// Balanced desktop and mobile preset with velocity-weighted forward lookahead and gentle idle pacing.
    public static final VirtualPrefetchPolicy DEFAULT =
            new VirtualPrefetchPolicy(true, 320f, 80f, 0.15f, 960f, 3);

    /// Lighter preset suited for low-memory, embedded, or KMS targets.
    public static final VirtualPrefetchPolicy COMPACT =
            new VirtualPrefetchPolicy(true, 160f, 48f, 0.10f, 320f, 2);

    /// Validates all extents, lookahead factors, and per-frame idle budgets.
    public VirtualPrefetchPolicy {
        if (!Float.isFinite(forwardExtentDp) || forwardExtentDp < 0f) {
            throw new IllegalArgumentException("forwardExtentDp must be finite and >= 0: " + forwardExtentDp);
        }
        if (!Float.isFinite(trailingExtentDp) || trailingExtentDp < 0f) {
            throw new IllegalArgumentException("trailingExtentDp must be finite and >= 0: " + trailingExtentDp);
        }
        if (!Float.isFinite(velocityLookaheadSeconds) || velocityLookaheadSeconds < 0f) {
            throw new IllegalArgumentException("velocityLookaheadSeconds must be finite and >= 0: " + velocityLookaheadSeconds);
        }
        if (!Float.isFinite(maxForwardExtentDp) || maxForwardExtentDp < forwardExtentDp) {
            throw new IllegalArgumentException("maxForwardExtentDp must be finite and >= forwardExtentDp: " + maxForwardExtentDp);
        }
        if (idleBudgetPerFrame < (enabled ? 1 : 0)) {
            throw new IllegalArgumentException("idleBudgetPerFrame must be >= " + (enabled ? 1 : 0) + ": " + idleBudgetPerFrame);
        }
    }
}
