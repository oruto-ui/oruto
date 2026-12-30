package org.glavo.oruto.core.input;

import java.util.Objects;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A controller, remote, or rotary encoder navigation intent routed through the focused subtree
/// or a device-bound {@link NavigationGroupId}.
@NotNullByDefault
public record UINavigationEvent(
        UINavigationAction action,
        boolean repeat,
        long controllerId,
        long timestampNanos,
        int stepCount,
        float rawDelta,
        @Nullable NavigationGroupId targetGroup
) {
    /// Requires a semantic action and a positive step count.
    public UINavigationEvent {
        Objects.requireNonNull(action);
        if (stepCount < 1) throw new IllegalArgumentException("stepCount must be >= 1");
    }

    /// Backward-compatible constructor defaulting {@code targetGroup = null}.
    public UINavigationEvent(UINavigationAction action, boolean repeat, long controllerId,
                             long timestampNanos, int stepCount, float rawDelta) {
        this(action, repeat, controllerId, timestampNanos, stepCount, rawDelta, null);
    }

    /// Backward-compatible constructor defaulting {@code stepCount = 1}, {@code rawDelta = 0f}, and {@code targetGroup = null}.
    public UINavigationEvent(UINavigationAction action, boolean repeat, long controllerId, long timestampNanos) {
        this(action, repeat, controllerId, timestampNanos, 1, 0f, null);
    }
}
