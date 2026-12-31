package org.glavo.oruto.core.component;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.LayoutAnimationSpec;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.animation.SharedElementSpec;
import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.internal.CompositionAttachment;
import org.glavo.oruto.core.scroll.ScrollTransformSpec;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.CompositionTrack;
import org.glavo.oruto.scene.composition.ScrollExpression;
import org.glavo.oruto.scene.composition.ScrollOpacityTrack;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Sparse animation, transition, shared-element, and scroll-driven compositor track helpers for {@link Widget}.
@NotNullByDefault
final class WidgetAnimationSupport {
    /// Subtree policy, omitted for ordinary inheriting widgets.
    static final PropertyKey<TransactionPolicy> TRANSACTION_POLICY = new PropertyKey<>();
    /// Optional explicit local animation override (`true`/`false`), omitted when inheriting.
    static final PropertyKey<Boolean> LOCAL_ANIMATIONS_ENABLED = new PropertyKey<>();
    /// Optional layout motion, independent of explicit visual decorators.
    static final PropertyKey<LayoutAnimationSpec> LAYOUT_ANIMATION = new PropertyKey<>();
    /// Identity of the latest virtual row occupying this slot.
    static final PropertyKey<Long> ROW_GENERATION = new PropertyKey<>();
    /// Motion applied to a new mount.
    static final PropertyKey<PresenceTransition> ENTER = new PropertyKey<>();
    /// Motion applied to the last immutable drawing after disposal.
    static final PropertyKey<PresenceTransition> EXIT = new PropertyKey<>();
    /// Optional identity for matching elements across containers.
    static final PropertyKey<SharedElementSpec> SHARED_ELEMENT = new PropertyKey<>();
    /// Application-provided visual transitions.
    static final PropertyKey<CompositionBinding> ANIMATION = new PropertyKey<>();
    /// Declarative scroll-driven transform attachment.
    static final PropertyKey<ScrollTransformBinding> SCROLL_TRANSFORM = new PropertyKey<>();
    /// Declarative scroll-driven opacity attachment.
    static final PropertyKey<ScrollOpacityBinding> SCROLL_OPACITY = new PropertyKey<>();

    /// Stores a scroll-driven transform spec paired with its stable compositor slot.
    @NotNullByDefault
    record ScrollTransformBinding(Widget source, ScrollTransformSpec spec, CompositionSlot slot) {}

    /// Stores a scroll-driven opacity expression builder paired with its stable compositor slot.
    @NotNullByDefault
    record ScrollOpacityBinding(Widget source, Function<ScrollExpression, ScrollExpression> builder,
                                CompositionSlot slot) {}

    /// Utility class.
    private WidgetAnimationSupport() {}

    /// Attaches or clears a zero-layout scroll-driven transform track.
    static void scrollDrivenTransform(Widget widget, @Nullable ScrollableViewport source,
                                      @Nullable ScrollTransformSpec spec) {
        if (spec == null) {
            widget.store(SCROLL_TRANSFORM, null);
        } else {
            Objects.requireNonNull(source, "source");
            if (!(source instanceof Widget sourceWidget)) {
                throw new IllegalArgumentException("ScrollableViewport must be a Widget");
            }
            widget.store(SCROLL_TRANSFORM, new ScrollTransformBinding(sourceWidget, spec, CompositionSlot.allocate()));
        }
        widget.markDirty(DirtyDomain.PAINT);
    }

    /// Attaches or clears a zero-layout scroll-driven opacity track.
    static void scrollDrivenOpacity(Widget widget, @Nullable ScrollableViewport source,
                                    @Nullable Function<ScrollExpression, ScrollExpression> opacityExpr) {
        if (opacityExpr == null) {
            widget.store(SCROLL_OPACITY, null);
        } else {
            Objects.requireNonNull(source, "source");
            if (!(source instanceof Widget sourceWidget)) {
                throw new IllegalArgumentException("ScrollableViewport must be a Widget");
            }
            widget.store(SCROLL_OPACITY, new ScrollOpacityBinding(sourceWidget, opacityExpr, CompositionSlot.allocate()));
        }
        widget.markDirty(DirtyDomain.PAINT);
    }

    /// Releases the sparse animation slot when the last application track is removed.
    static void updateAnimation(Widget widget, @Nullable CompositionTrack transform,
                                @Nullable CompositionTrack opacity, @Nullable CompositionTrack clip) {
        widget.store(ANIMATION, transform == null && opacity == null && clip == null
                ? null : new CompositionBinding(transform, opacity, clip));
    }

    /// Resolves application overrides, scroll-driven expressions, and skin motion for projection.
    static @Nullable CompositionBinding projectedComposition(Widget widget, Rect bounds, long nowNanos) {
        @Nullable var result = widget.compositionBinding(bounds, nowNanos);
        @Nullable var scrollTransform = widget.property(SCROLL_TRANSFORM);
        @Nullable var scrollOpacity = widget.property(SCROLL_OPACITY);
        if ((scrollTransform != null || scrollOpacity != null) && widget.animationsEnabled()) {
            @Nullable CompositionTrack tx = null;
            @Nullable CompositionTrack op = null;
            if (scrollTransform != null) {
                long id = scrollTransform.source().nodeId();
                tx = scrollTransform.spec().build(
                        scrollTransform.slot().id(),
                        ScrollExpression.scrollOffsetX(id),
                        ScrollExpression.scrollOffsetY(id),
                        bounds);
            }
            if (scrollOpacity != null) {
                long id = scrollOpacity.source().nodeId();
                op = new ScrollOpacityTrack(
                        scrollOpacity.slot().id(),
                        scrollOpacity.builder().apply(ScrollExpression.scrollOffsetY(id)));
            }
            result = new CompositionBinding(tx, op, null).over(result);
        }
        @Nullable var animation = widget.property(ANIMATION);
        if (animation != null) result = animation.over(result);
        @Nullable var attachment = widget.property(CompositionAttachment.KEY);
        if (attachment == null) return result;
        @Nullable var motion = attachment.project().apply(bounds);
        return motion == null ? result : motion.over(result);
    }
}
