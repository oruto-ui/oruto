package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// High-level category of a routed input event recorded by {@link EventTraceListener}.
@NotNullByDefault
public enum EventRouteKind {
    /// Pointer press, release, move, hover, scroll, cancel, or transform events.
    POINTER,
    /// Physical and logical keyboard events and pre-routing key filters or shortcuts.
    KEY,
    /// Semantic UI navigation intents (directional focus, rotary step, confirm, cancel).
    NAVIGATION,
    /// Raw gamepad button and axis events.
    GAMEPAD,
    /// Gesture arena recognition and ownership transitions.
    GESTURE
}
