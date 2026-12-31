package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.LayoutAnimationMode;
import org.glavo.oruto.core.animation.LayoutAnimationSpec;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.TransitionSpec;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionClipTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A single-child container that reflows its content at intermediate sizes on the UI thread.
/// A content change discovers the destination using one natural measurement. Each subsequent
/// frame measures the child once at the interpolated size, subject to the parent's constraints.
@NotNullByDefault
public final class AnimatedSizeWidget extends ContainerWidget implements FrameTicker {
    /// Width and height share the transition clock but preserve independent spring velocities.
    @NotNullByDefault
    private static final class Axis {
        /// Latest displayed extent.
        private float value;
        /// Natural destination of the current transition.
        private float target;
        /// Initial extent of the active tween.
        private float from;
        /// Oscillator for the active spring.
        private @Nullable SpringState spring;

        /// Starts a transition or snaps when no motion was requested.
        void redirect(float extent, @Nullable TransitionSpec spec) {
            from = value;
            target = extent;
            float velocity = spring == null ? 0 : spring.velocity();
            spring = spec instanceof SpringTransition s ? new SpringState(s.spec(), value, velocity, extent) : null;
            if (spec == null) value = extent;
        }

        /// Samples a spring and reports whether the destination has been reached.
        boolean advance(float seconds) {
            var state = Objects.requireNonNull(spring);
            value = state.advance(seconds);
            return state.isAtRest();
        }

        /// Samples an eased tween, preserving the exact destination on completion.
        void interpolate(float progress) {
            value = progress == 1 ? target : from + (target - from) * progress;
        }
    }

    /// Current physical width.
    private final Axis width = new Axis();
    /// Current physical height.
    private final Axis height = new Axis();
    /// Active motion, cleared at rest or on unmount.
    private @Nullable TransitionSpec motion;
    /// Last spring sample or tween origin on the UI frame clock.
    private long sampleTime;
    /// Last constraints used to discover the natural destination.
    private @Nullable BoxConstraints limits;
    /// Content whose size determined the latest destination.
    private @Nullable Widget measuredChild;
    /// Natural content can temporarily extend outside the displayed size on a retarget.
    private boolean clipChild;
    /// Stable slot for a static aperture during natural measurement.
    private long clipSlot;

    /// Creates a content-sized box with a smooth spring.
    public AnimatedSizeWidget() {
        spring(SpringSpec.SMOOTH);
    }

    /// Creates an empty size animator.
    public static AnimatedSizeWidget create() {
        return new AnimatedSizeWidget();
    }

    /// Wraps one child with the default spring.
    public static AnimatedSizeWidget of(Widget child) {
        return create().child(child);
    }

    /// Replaces the sole child.
    public AnimatedSizeWidget child(WidgetSource child) {
        return children(child);
    }

    /// Accepts at most one child.
    @Override public AnimatedSizeWidget children(WidgetSource... sources) {
        if (sources.length > 1) throw new IllegalArgumentException("AnimatedSizeWidget accepts only one child");
        super.children(sources);
        return this;
    }

    /// Configures the local size spring used outside animation transactions.
    public AnimatedSizeWidget spring(SpringSpec spring) {
        return transition(new SpringTransition(spring));
    }

    /// Configures the local size transition used outside animation transactions.
    public AnimatedSizeWidget transition(TransitionSpec transition) {
        animateLayout(new LayoutAnimationSpec(Objects.requireNonNull(transition), LayoutAnimationMode.RELAYOUT, false));
        return this;
    }

    /// Binds the UI ticker to this mount.
    @Override protected void onMount() {
        runtime().addTicker(mountScope(), this);
    }

    /// A remount establishes a new baseline without inheriting motion or ownership.
    @Override protected void onUnmount() {
        limits = null;
        motion = null;
        measuredChild = null;
        clipChild = false;
        clipSlot = 0;
    }

    /// Requests frames only while the displayed size is moving and animations are enabled.
    @Override public boolean isActive() {
        return motion != null && animationsEnabled();
    }

    /// Advances both axes before this frame's single layout pass.
    @Override public void tick(long frameTimeNanos) {
        if (!animationsEnabled()) {
            width.value = width.target;
            height.value = height.target;
            motion = null;
            runtime().invalidateTickerOwner(this, DirtyDomain.LAYOUT);
            return;
        }
        long elapsed = Math.max(0, frameTimeNanos - sampleTime);
        if (motion instanceof TweenTransition tween) {
            float fraction = Math.min(1f, elapsed / (float) tween.durationNanos());
            float progress = fraction == 1 ? 1 : tween.easing().apply(fraction);
            width.interpolate(progress);
            height.interpolate(progress);
            if (fraction == 1) motion = null;
        } else if (motion instanceof SpringTransition) {
            float seconds = elapsed * 1e-9f;
            boolean widthSettled = width.advance(seconds);
            boolean heightSettled = height.advance(seconds);
            if (widthSettled && heightSettled) motion = null;
            sampleTime = frameTimeNanos;
        }
        runtime().invalidateTickerOwner(this, DirtyDomain.LAYOUT);
    }

    /// Discovers a fresh target only when content or available space changes.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        @Nullable var child = children().isEmpty() ? null : children().getFirst();
        @Nullable var local = layoutAnimation();
        @Nullable var own = effectiveTransaction();
        @Nullable var content = child == null ? null : child.effectiveTransaction();
        boolean snap = limits == null || constraints.isTight() || local == null || local.mode() != LayoutAnimationMode.RELAYOUT
                || !animationsEnabled()
                || own != null && own.disablesAnimation() || content != null && content.disablesAnimation();
        boolean discover = snap || motion == null || child != measuredChild || !constraints.equals(limits)
                || child != null && (child.dirtyMask() & DirtyDomain.LAYOUT.mask()) != 0;
        LayoutMetrics metrics;
        if (child == null) {
            metrics = LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        } else {
            var input = discover ? constraints : BoxConstraints.tightFor(
                    Math.clamp(width.value, constraints.minWidth(), constraints.maxWidth()),
                    Math.clamp(height.value, constraints.minHeight(), constraints.maxHeight()));
            metrics = cx.layout(child, input, cx.parentUsesBaseline());
            cx.place(child, 0, 0);
        }
        if (discover && (snap || width.target != metrics.width() || height.target != metrics.height())) {
            @Nullable var tx = content != null ? content : own;
            @Nullable TransitionSpec chosen = tx != null && tx.spec() != null ? tx.spec()
                    : local == null ? null : local.transition();
            if (snap || chosen instanceof TweenTransition tween && tween.durationNanos() == 0) chosen = null;
            width.redirect(metrics.width(), chosen);
            height.redirect(metrics.height(), chosen);
            motion = chosen;
            sampleTime = runtime().frameTimeNanos();
        }
        limits = constraints;
        measuredChild = child;
        float w = Math.clamp(width.value, constraints.minWidth(), constraints.maxWidth());
        float h = Math.clamp(height.value, constraints.minHeight(), constraints.maxHeight());
        clipChild = metrics.width() > w || metrics.height() > h;
        return new LayoutMetrics(w, h, metrics.alphabeticBaseline(), metrics.centralBaseline());
    }

    /// Clips the natural-size discovery frame until the child can reflow into the displayed size.
    @Override protected @Nullable CompositionBinding compositionBinding(Rect bounds, long nowNanos) {
        if (!clipChild) return null;
        if (clipSlot == 0) clipSlot = CompositionSlot.allocate().id();
        return new CompositionBinding(null, null, new MotionClipTrack(clipSlot,
                new ScalarMotion.Constant(bounds.x()), new ScalarMotion.Constant(bounds.y()),
                new ScalarMotion.Constant(bounds.maxX()), new ScalarMotion.Constant(bounds.maxY()),
                new ScalarMotion.Constant(0)));
    }
}
