package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Separates absolute document offsets from the translation of placed children.
@NotNullByDefault
public interface ScrollableViewport {
    /// Horizontal position, absent on vertical-only viewports.
    @Nullable ScrollPosition horizontalScrollPosition();

    /// Vertical position, absent on horizontal-only viewports.
    @Nullable ScrollPosition verticalScrollPosition();

    /// Horizontal offset subtracted from child coordinates for paint and hit testing.
    default double scrollTranslationX() { return 0; }

    /// Vertical offset subtracted from child coordinates for paint and hit testing.
    default double scrollTranslationY() { return 0; }

    /// Whether unconsumed travel may continue to another enclosing viewport.
    default boolean scrollChaining() { return true; }

    /// Whether user-initiated scrolling (wheel, drag, or right-stick) is allowed on this viewport.
    default boolean canUserScroll() { return true; }

    /// Notifies the viewport that a continuous user scroll gesture (such as right-stick scroll) ended
    /// so snap policies can settle cleanly.
    default void onUserScrollEnd() {}

    /// Whether this viewport has logical room for travel in the given direction.
    default boolean canAcceptChainedScroll(ScrollAxis axis, double delta) {
        @Nullable var position = axis == ScrollAxis.HORIZONTAL ? horizontalScrollPosition() : verticalScrollPosition();
        return position != null && (delta > 0 && position.offset() < position.maxScrollExtent()
                || delta < 0 && position.offset() > position.minScrollExtent());
    }

    /// Applies travel from a descendant and returns the unused displacement.
    default double consumeChainedScroll(ScrollAxis axis, double delta) {
        @Nullable var position = axis == ScrollAxis.HORIZONTAL ? horizontalScrollPosition() : verticalScrollPosition();
        return position == null ? delta : position.consumeDelta(delta);
    }

    /// Applies bounded movement on both supported axes.
    default boolean scrollByClamped(double dx, double dy) {
        @Nullable var horizontal = horizontalScrollPosition();
        @Nullable var vertical = verticalScrollPosition();
        boolean moved = false;
        if (horizontal != null && dx != 0) moved = horizontal.scrollBy(dx);
        if (vertical != null && dy != 0) moved |= vertical.scrollBy(dy);
        return moved;
    }

    /// Seeks all supported axes.
    default void jumpTo(double x, double y) {
        @Nullable var horizontal = horizontalScrollPosition();
        @Nullable var vertical = verticalScrollPosition();
        if (horizontal != null) horizontal.jumpTo(x);
        if (vertical != null) vertical.jumpTo(y);
    }
}
