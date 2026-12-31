package org.glavo.oruto.core.input;

import java.util.Objects;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.glavo.oruto.spi.controller.ControllerKind;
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
        @Nullable NavigationGroupId targetGroup,
        NavigationActionPhase phase,
        ControllerKind sourceKind
) {
    /// Requires a semantic action, positive step count, phase, and originating device kind.
    public UINavigationEvent {
        Objects.requireNonNull(action);
        Objects.requireNonNull(phase);
        Objects.requireNonNull(sourceKind);
        if (stepCount < 1) throw new IllegalArgumentException("stepCount must be >= 1");
    }

    /// Creates an event defaulting {@code phase} from {@code repeat} and {@code sourceKind = GAMEPAD}.
    public UINavigationEvent(UINavigationAction action, boolean repeat, long controllerId, long timestampNanos,
                             int stepCount, float rawDelta, @Nullable NavigationGroupId targetGroup) {
        this(action, repeat, controllerId, timestampNanos, stepCount, rawDelta, targetGroup,
                repeat ? NavigationActionPhase.REPEAT : NavigationActionPhase.PRESSED, ControllerKind.GAMEPAD);
    }

    /// Creates an event defaulting {@code stepCount = 1}, {@code rawDelta = 0f}, and {@code targetGroup = null}.
    public UINavigationEvent(UINavigationAction action, boolean repeat, long controllerId, long timestampNanos) {
        this(action, repeat, controllerId, timestampNanos, 1, 0f, null,
                repeat ? NavigationActionPhase.REPEAT : NavigationActionPhase.PRESSED, ControllerKind.GAMEPAD);
    }

    /// Returns whether this event represents a press or hold repeat rather than a release.
    public boolean isPressedOrRepeat() {
        return phase != NavigationActionPhase.RELEASED;
    }
}
