package org.glavo.oruto.core.internal;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.animation.LayoutAnimationMode;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TransitionSpec;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.scene.composition.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/// Immutable per-mount FLIP history. Each candidate lives in its scene fragment until atomic publication.
@NotNullByDefault
public record FlipLayoutTracker(Rect bounds, @Nullable MountId viewport, double originX, double originY,
                                long generation, LayoutAnimationMode mode, long transformSlot, long clipSlot,
                                @Nullable MotionTransformTrack transform, @Nullable MotionClipTrack clip) {
    /// Stationary translation and rotation.
    private static final ScalarMotion ZERO = new ScalarMotion.Constant(0);
    /// Unit scale.
    private static final ScalarMotion ONE = new ScalarMotion.Constant(1);

    /// Change of coordinates already animated by an enclosing FLIP in this viewport.
    @NotNullByDefault
    public record Change(Rect before, Rect after, float scaleX, float scaleY) {}

    /// Avoids applying a container's displacement or resizing twice to animated descendants.
    public @Nullable Change childChange(@Nullable FlipLayoutTracker prior, @Nullable Change inherited) {
        if (transform == null || prior == null || transform == prior.transform) return inherited;
        var old = prior.bounds;
        boolean scales = mode == LayoutAnimationMode.BOUNDS_SCALE;
        return new Change(old, bounds, scales ? ratio(bounds.width(), old.width()) : 1,
                scales ? ratio(bounds.height(), old.height()) : 1);
    }

    /// Zero-area boxes cannot define a reversible scale.
    private static float ratio(float next, float old) {
        return old > 0 && next > 0 ? next / old : 1;
    }

    /// Captures snapped geometry after the single layout pass. Unchanged fragments retain their identity.
    public static @Nullable FlipLayoutTracker stage(Widget widget, Rect bounds, long now,
                                                   @Nullable FlipLayoutTracker previous, @Nullable Change inherited) {
        @Nullable var spec = widget.layoutAnimation();
        if (spec == null) {
            @Nullable var parent = widget.parent();
            spec = parent == null ? null : parent.layoutAnimation();
            if (spec == null || !spec.animateChildren()) return null;
        }
        var mode = spec.mode();
        if (mode == LayoutAnimationMode.RELAYOUT) return null;

        @Nullable MountId viewport = null;
        double originX = 0, originY = 0;
        for (@Nullable var p = widget.parent(); p != null; p = p.parent()) {
            if (p instanceof ScrollableViewport scroll) {
                viewport = p.mountId();
                // Virtual collections place children against a floating document origin.
                @Nullable var x = scroll.horizontalScrollPosition();
                @Nullable var y = scroll.verticalScrollPosition();
                if (x != null) originX = x.offset() - scroll.scrollTranslationX();
                if (y != null) originY = y.offset() - scroll.scrollTranslationY();
                break;
            }
        }
        long generation = widget.layoutAnimationGeneration();
        if (previous == null || previous.generation != generation || !Objects.equals(previous.viewport, viewport)
                || previous.mode != mode) {
            return new FlipLayoutTracker(bounds, viewport, originX, originY, generation, mode, 0, 0, null, null);
        }

        @Nullable var tx = widget.effectiveTransaction();
        boolean snap = widget.environment().get(Environment.REDUCED_MOTION) || tx != null && tx.disablesAnimation();
        boolean moved = !bounds.equals(previous.bounds) || inherited != null;
        boolean rebased = previous.originX != originX || previous.originY != originY;
        @Nullable var transform = previous.transform;
        @Nullable var clip = previous.clip;
        if (!moved) {
            if (snap || transform != null && !transform.isActiveAt(now)) transform = null;
            if (snap || clip != null && !clip.isActiveAt(now)) clip = null;
            if (!rebased && transform == previous.transform && clip == previous.clip) return previous;
        } else {
            @Nullable var chosen = tx != null && tx.spec() != null ? tx.spec() : spec.transition();
            @Nullable var timing = snap || rebased || chosen == null ? null : Timing.of(chosen, now);
            if (timing != null) return previous.redirect(widget, bounds, timing, inherited);
            transform = null;
            clip = null;
        }
        return new FlipLayoutTracker(bounds, viewport, originX, originY, generation, mode, previous.transformSlot,
                previous.clipSlot, transform, clip);
    }

    /// Re-expresses the presented pose and velocity relative to the new layout.
    private FlipLayoutTracker redirect(Widget widget, Rect next, Timing timing, @Nullable Change parent) {
        float fx = parent == null ? 1 : parent.scaleX;
        float fy = parent == null ? 1 : parent.scaleY;
        float x = parent == null ? bounds.x() : parent.after.x() + (bounds.x() - parent.before.x()) * fx;
        float y = parent == null ? bounds.y() : parent.after.y() + (bounds.y() - parent.before.y()) * fy;
        var tx = timing.move(transform == null ? ZERO : transform.translateX(), fx, x - next.x(), 0);
        var ty = timing.move(transform == null ? ZERO : transform.translateY(), fy, y - next.y(), 0);
        ScalarMotion sx = ONE, sy = ONE;
        long transformId = transformSlot, clipId = clipSlot;
        @Nullable MotionClipTrack aperture = null;
        if (mode == LayoutAnimationMode.BOUNDS_SCALE && !next.isEmpty()) {
            sx = timing.move(transform == null ? ONE : transform.scaleX(), bounds.width() * fx / next.width(), 0, 1);
            sy = timing.move(transform == null ? ONE : transform.scaleY(), bounds.height() * fy / next.height(), 0, 1);
        } else if (mode == LayoutAnimationMode.BOUNDS_CLIP) {
            var right = timing.move(clip == null ? new ScalarMotion.Constant(bounds.maxX()) : clip.right(),
                    fx, next.x() - bounds.x() * fx, next.maxX());
            var bottom = timing.move(clip == null ? new ScalarMotion.Constant(bounds.maxY()) : clip.bottom(),
                    fy, next.y() - bounds.y() * fy, next.maxY());
            if (right.isActiveAt(timing.now) || bottom.isActiveAt(timing.now)) {
                if (clipId == 0) clipId = CompositionSlot.allocate().id();
                var radii = widget.presented(StyleKey.CORNER_RADII);
                float radius = radii.topLeft();
                if (radius != radii.topRight() || radius != radii.bottomRight() || radius != radii.bottomLeft()) {
                    radius = 0;
                }
                aperture = new MotionClipTrack(clipId, new ScalarMotion.Constant(next.x()),
                        new ScalarMotion.Constant(next.y()), right, bottom, new ScalarMotion.Constant(radius));
            }
        }
        @Nullable MotionTransformTrack motion = null;
        if (tx.isActiveAt(timing.now) || ty.isActiveAt(timing.now)
                || sx.isActiveAt(timing.now) || sy.isActiveAt(timing.now)) {
            if (transformId == 0) transformId = CompositionSlot.allocate().id();
            motion = new MotionTransformTrack(transformId, tx, ty, sx, sy, ZERO, next.x(), next.y());
        }
        return new FlipLayoutTracker(next, viewport, originX, originY, generation, mode,
                transformId, clipId, motion, aperture);
    }

    /// One clock sample and one set of transition parameters for every redirected axis.
    @NotNullByDefault
    private record Timing(long now, @Nullable CompositionSpring spring, long duration, @Nullable CompositionCurve curve) {
        /// UI-only easings and undamped springs snap instead of installing UI frame callbacks.
        static @Nullable Timing of(TransitionSpec spec, long now) {
            if (spec instanceof SpringTransition transition) {
                var s = transition.spec();
                if (s.damping() == 0) return null;
                var spring = new CompositionSpring(s.stiffness(), s.damping(), s.mass(), s.restThreshold());
                return new Timing(now, spring, 0, null);
            }
            var tween = (TweenTransition) spec;
            @Nullable var curve = tween.easing().toCompositionCurve();
            return curve == null || tween.durationNanos() == 0 ? null : new Timing(now, null, tween.durationNanos(), curve);
        }

        /// Preserves the physical velocity, including the change of units when the box is rescaled.
        ScalarMotion move(ScalarMotion old, float factor, float offset, float target) {
            float from = old.sample(now) * factor + offset;
            float velocity = old.velocityAt(now) * factor;
            if (from == target && velocity == 0) return new ScalarMotion.Constant(target);
            if (spring != null) return new ScalarMotion.Spring(from, target, velocity, now, spring);

            var easing = Objects.requireNonNull(curve);
            double tangent = 0;
            if (old.isActiveAt(now)) {
                // The correction contributes zero value and zero final slope.
                tangent = velocity * (duration * 1e-9);
                if (target != from) {
                    double slope = easing instanceof CompositionCurve.Linear ? 1
                            : ((double) easing.sample(.001f) - easing.sample(0)) / .001f;
                    tangent = tangent / ((double) target - from) - slope;
                }
            }
            return new ScalarMotion.Tween(from, target, now, duration, easing, CompositionRepeat.ONCE,
                    (float) Math.clamp(tangent, -Float.MAX_VALUE, Float.MAX_VALUE));
        }
    }
}
