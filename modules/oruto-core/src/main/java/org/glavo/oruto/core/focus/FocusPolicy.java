package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.NotNullByDefault;

/// Inheritable policy governing which input origins may move keyboard focus to a widget or subtree.
@NotNullByDefault
public enum FocusPolicy {
    /// Inherits the effective policy from the nearest ancestor defining a non-{@code INHERIT} policy
    /// (defaulting to {@link #STANDARD} at the root).
    INHERIT,
    /// Accepts focus from pointer, keyboard, gamepad, encoder, accessibility, and programmatic requests.
    STANDARD,
    /// Rejects {@link FocusOrigin#POINTER} focus requests so clicks activate controls without stealing focus,
    /// while keyboard, gamepad, encoder, accessibility, and programmatic requests still acquire focus.
    KEYBOARD_ONLY,
    /// Never acquires focus from any input or programmatic request and is excluded from traversal.
    NEVER_ACTIVATE
}
