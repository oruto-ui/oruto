package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

import java.util.Objects;

/// Immutable input and physics settings shared by scrollable viewports.
@SuppressWarnings("exports")
@NotNullByDefault
public record ScrollBehavior(ScrollPhysics physics, boolean userScrollEnabled, boolean touchDragEnabled,
                             boolean pointerDragEnabled, boolean scrollChaining) {
    /// Touch and wheel scrolling with hard boundaries and nested chaining.
    public static final ScrollBehavior DEFAULT = new ScrollBehavior(ScrollPhysics.clamping(), true, true, false, true);

    /// Requires a boundary and coasting policy.
    public ScrollBehavior { Objects.requireNonNull(physics); }

    /// Returns a copy with the given boundary and coasting policy.
    public ScrollBehavior withPhysics(ScrollPhysics value) {
        return new ScrollBehavior(value, userScrollEnabled, touchDragEnabled, pointerDragEnabled, scrollChaining);
    }

    /// Returns a copy with the given user input setting.
    public ScrollBehavior withUserScrollEnabled(boolean value) {
        return new ScrollBehavior(physics, value, touchDragEnabled, pointerDragEnabled, scrollChaining);
    }

    /// Returns a copy with the given touch drag setting.
    public ScrollBehavior withTouchDragEnabled(boolean value) {
        return new ScrollBehavior(physics, userScrollEnabled, value, pointerDragEnabled, scrollChaining);
    }

    /// Returns a copy with the given mouse and pen drag setting.
    public ScrollBehavior withPointerDragEnabled(boolean value) {
        return new ScrollBehavior(physics, userScrollEnabled, touchDragEnabled, value, scrollChaining);
    }

    /// Returns a copy with the given nested chaining setting.
    public ScrollBehavior withScrollChaining(boolean value) {
        return new ScrollBehavior(physics, userScrollEnabled, touchDragEnabled, pointerDragEnabled, value);
    }
}
