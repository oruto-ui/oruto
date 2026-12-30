package org.glavo.oruto.core.scroll;

import org.glavo.oruto.core.animation.SpringSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Rewritten coast resting destination and optional settling spring returned by an {@link InertiaModifier}.
@NotNullByDefault
public record InertiaOutcome(double targetOffset, @Nullable SpringSpec spring) {
    /// Rejects non-finite targets.
    public InertiaOutcome {
        if (!Double.isFinite(targetOffset)) {
            throw new IllegalArgumentException("Nonfinite inertia target: " + targetOffset);
        }
    }
}
