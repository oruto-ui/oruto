package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Order of traversal through the retained parent chain.
@SuppressWarnings("exports")
@NotNullByDefault
public enum EventPhase {
    /// From root towards the target.
    CAPTURING,
    /// At the original target.
    AT_TARGET,
    /// From the target's parent towards the root.
    BUBBLING
}
