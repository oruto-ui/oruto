package org.glavo.oruto.scene.composition;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Compositor opacity track driven purely by live {@link org.glavo.oruto.scene.tree.ScrollNode} state.
/// Returns {@code isActiveAt(...) == false} so stationary scroll views never wake the frame pump.
@NotNullByDefault
public record ScrollOpacityTrack(long slotId, ScrollExpression opacity) implements CompositionTrack {
    /// Validates target slot and opacity expression.
    public ScrollOpacityTrack {
        if (slotId <= 0L) throw new IllegalArgumentException("Invalid slotId: " + slotId);
        Objects.requireNonNull(opacity, "opacity");
    }

    /// Pure scroll-driven tracks never require time-based idle ticks.
    @Override public boolean isActiveAt(long nowNanos) {
        return false;
    }
}
