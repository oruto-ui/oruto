package org.glavo.oruto.core.scroll;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Mutable single-dispatch context bubbled up the widget tree by {@link Widget#bringIntoView}.
///
/// Each scrolling ancestor updates {@link #setTargetRect(Rect)} by subtracting the scroll delta
/// it applied and leaves propagation running so enclosing scroll containers also reveal the target.
@NotNullByDefault
public final class BringIntoViewEvent {
    /// Widget that initiated the reveal request.
    private final Widget originalSource;
    /// Requested alignment and animation options.
    private final BringIntoViewOptions options;
    /// Current target rectangle in the active ancestor's local coordinate space.
    private Rect targetRect;
    /// Optional unobscured viewport rectangle in the active ancestor's local coordinate space
    /// (for example, when a software keyboard covers the bottom of the surface).
    private @Nullable Rect unobscuredViewport;
    /// Whether an ancestor stopped further bubbling.
    private boolean handled;
    /// Whether at least one ancestor expanded or scrolled to reveal the target.
    private boolean revealed;

    /// Creates a bubbling event starting at {@code originalSource}.
    public BringIntoViewEvent(Widget originalSource, Rect targetRect, BringIntoViewOptions options) {
        this(originalSource, targetRect, options, null);
    }

    /// Creates a bubbling event starting at {@code originalSource} with an optional unobscured viewport rect.
    public BringIntoViewEvent(Widget originalSource, Rect targetRect, BringIntoViewOptions options,
                              @Nullable Rect unobscuredViewport) {
        this.originalSource = Objects.requireNonNull(originalSource, "originalSource");
        this.targetRect = Objects.requireNonNull(targetRect, "targetRect");
        this.options = Objects.requireNonNull(options, "options");
        this.unobscuredViewport = unobscuredViewport;
    }

    /// Widget that originally requested to be brought into view.
    public Widget originalSource() {
        return originalSource;
    }

    /// Current target rectangle in the receiving ancestor's local coordinate space.
    public Rect targetRect() {
        return targetRect;
    }

    /// Replaces the target rectangle after translating or scrolling.
    public void setTargetRect(Rect nextRect) {
        targetRect = Objects.requireNonNull(nextRect, "nextRect");
    }

    /// Optional unobscured viewport rectangle in the active ancestor's local coordinate space.
    public @Nullable Rect unobscuredViewport() {
        return unobscuredViewport;
    }

    /// Replaces the unobscured viewport rectangle while bubbling to outer ancestors.
    public void setUnobscuredViewport(@Nullable Rect viewport) {
        unobscuredViewport = viewport;
    }

    /// Alignment and animation configuration for this request.
    public BringIntoViewOptions options() {
        return options;
    }

    /// Reports whether an ancestor stopped further bubbling.
    public boolean isHandled() {
        return handled;
    }

    /// Stops propagation to outer ancestors.
    public void markHandled() {
        handled = true;
    }

    /// Reports whether at least one ancestor scrolled or expanded for this request.
    public boolean isRevealed() {
        return revealed;
    }

    /// Records that an ancestor scrolled or expanded to reveal the target.
    public void markRevealed() {
        revealed = true;
    }
}
