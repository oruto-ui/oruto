package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Four-phase nested scroll participant installed on an ancestor widget.
///
/// Sign convention matches {@link NestedScrollDelta} and {@link NestedScrollVelocity}:
/// positive deltas/velocities increase scroll offset (toward trailing/bottom edge), while
/// negative deltas/velocities decrease scroll offset (toward leading/top edge).
/// Every returned consumed value is clamped by {@link NestedScrollDispatcher} to {@code [0, available]}
/// with matching sign.
@NotNullByDefault
public interface NestedScrollConnection {
    /// No-op connection consuming neither scroll deltas nor fling velocities.
    NestedScrollConnection NOOP = new NestedScrollConnection() {};

    /// Invoked outermost-to-innermost before descendants scroll.
    /// Returns the portion of {@code available} consumed by this connection.
    default NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
        return NestedScrollDelta.ZERO;
    }

    /// Invoked innermost-to-outermost after descendants scroll.
    /// Returns the portion of {@code available} consumed by this connection.
    default NestedScrollDelta onPostScroll(NestedScrollDelta consumed, NestedScrollDelta available,
                                           NestedScrollSource source) {
        return NestedScrollDelta.ZERO;
    }

    /// Invoked outermost-to-innermost before descendants start a fling.
    /// Returns the portion of {@code available} velocity consumed by this connection.
    default NestedScrollVelocity onPreFling(NestedScrollVelocity available) {
        return NestedScrollVelocity.ZERO;
    }

    /// Invoked innermost-to-outermost after a descendant fling ends or hits a boundary with residual velocity.
    /// Returns the portion of {@code available} velocity consumed by this connection.
    default NestedScrollVelocity onPostFling(NestedScrollVelocity consumed, NestedScrollVelocity available) {
        return NestedScrollVelocity.ZERO;
    }
}
