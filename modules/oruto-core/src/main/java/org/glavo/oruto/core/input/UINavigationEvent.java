package org.glavo.oruto.core.input;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.spi.controller.UINavigationAction;

/// A controller, remote, or rotary encoder navigation intent routed through the focused subtree.
@NotNullByDefault
public record UINavigationEvent(
        UINavigationAction action,
        boolean repeat,
        long controllerId,
        long timestampNanos,
        int stepCount,
        float rawDelta
) {
    /// Requires a semantic action and a positive step count.
    public UINavigationEvent {
        Objects.requireNonNull(action);
        if (stepCount < 1) throw new IllegalArgumentException("stepCount must be >= 1");
    }

    /// Backward-compatible constructor defaulting {@code stepCount = 1} and {@code rawDelta = 0f}.
    public UINavigationEvent(UINavigationAction action, boolean repeat, long controllerId, long timestampNanos) {
        this(action, repeat, controllerId, timestampNanos, 1, 0f);
    }
}
