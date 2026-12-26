package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.*;

/// Explicit directional links take precedence over spatial scoring.
@NotNullByDefault
@SuppressWarnings("exports")
public record FocusNeighbors(@Nullable FocusHandle up, @Nullable FocusHandle down,
                             @Nullable FocusHandle left, @Nullable FocusHandle right) {
    /// Leaves all directions to spatial traversal.
    public static FocusNeighbors empty() {
        return new FocusNeighbors(null, null, null, null);
    }

    /// Overrides the up neighbor.
    public FocusNeighbors up(FocusHandle handle) {
        return new FocusNeighbors(handle, down, left, right);
    }

    /// Overrides the down neighbor.
    public FocusNeighbors down(FocusHandle handle) {
        return new FocusNeighbors(up, handle, left, right);
    }

    /// Overrides the left neighbor.
    public FocusNeighbors left(FocusHandle handle) {
        return new FocusNeighbors(up, down, handle, right);
    }

    /// Overrides the right neighbor.
    public FocusNeighbors right(FocusHandle handle) {
        return new FocusNeighbors(up, down, left, handle);
    }
}
