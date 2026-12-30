package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.spi.controller.UINavigationAction;

/// A controller intent routed through the focused subtree.
@NotNullByDefault
public record UiNavigationEvent(UINavigationAction action, boolean repeat, long controllerId, long timestampNanos) {
    /// Requires a semantic action.
    public UiNavigationEvent { java.util.Objects.requireNonNull(action); }
}
