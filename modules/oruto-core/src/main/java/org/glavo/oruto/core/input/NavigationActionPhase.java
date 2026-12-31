package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Lifecycle phase of a routed {@link UINavigationEvent}.
@NotNullByDefault
public enum NavigationActionPhase {
    /// Initial button, stick, trigger, or remote press.
    PRESSED,
    /// Held repeat generated while the direction or button remains active.
    REPEAT,
    /// Button, stick, or trigger release.
    RELEASED
}
