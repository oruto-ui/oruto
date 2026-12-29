package org.glavo.oruto.theme.material3.internal;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A retargetable scalar spring. The first sample establishes the resting value.
@NotNullByDefault
public final class M3SpringValue implements FrameTicker {
    /// Domain affected by a change of position.
    private final DirtyDomain domain;
    /// Optional invalidation source for style bindings.
    private @Nullable IntSignal revision;
    /// Current position, initially unspecified.
    private float position = Float.NaN;
    /// Integration state during a transition.
    private @Nullable SpringState spring;
    /// Last spring specification used to start or retarget the oscillator.
    private @Nullable SpringSpec lastSpec;
    /// Ticker lifetime, shorter than the owning mount.
    private @Nullable EffectScope scope;
    /// Invalidation target.
    private @Nullable Widget owner;
    /// Previous presentation time.
    private long last = Long.MIN_VALUE;

    /// Creates a paint-only transition.
    public M3SpringValue() { this(DirtyDomain.PAINT); }

    /// Creates a transition affecting the specified domain.
    public M3SpringValue(DirtyDomain domain) { this.domain = domain; }

    /// Samples from a reactive style binding.
    public float bind(Widget widget, float target, SpringSpec spec) {
        if (revision == null) revision = Signal.ofInt(0);
        revision.get();
        return animateTo(widget, target, spec);
    }

    /// Retargets without losing velocity (including mid-flight spring spec changes) and returns the current sample.
    public float animateTo(Widget widget, float target, SpringSpec spec) {
        if (Float.isNaN(position) || !widget.isMounted() || reduced(widget)) {
            snap(target);
            lastSpec = spec;
        } else if (spring == null ? position != target : (spring.target() != target || !spec.equals(lastSpec))) {
            spring = new SpringState(spec, position, spring == null ? 0f : spring.velocity(), target);
            lastSpec = spec;
            if (spring.isAtRest()) {
                snap(target);
            } else if (scope == null) {
                owner = widget;
                scope = widget.mountScope().childScope();
                scope.onDispose(this::reset);
                widget.runtime().addTicker(scope, this);
            }
        }
        return position;
    }

    /// Whether animations should resolve immediately.
    private static boolean reduced(Widget widget) {
        return widget.environment().get(Environment.REDUCED_MOTION)
                || Material3Tokens.from(widget.environment()).motion() == Material3MotionScheme.REDUCED;
    }

    /// Current sample, snapping on changes to the motion preference.
    public float value() {
        if (spring != null && (owner == null || !owner.isMounted() || reduced(owner))) snap(spring.target());
        return Float.isNaN(position) ? 0f : position;
    }

    /// Sets a resting value without requesting another frame.
    public void snap(float value) {
        if (scope != null) scope.close();
        position = value;
    }

    /// Clears all state before reuse.
    public void detach() { snap(Float.NaN); }

    /// Drops the mount and clock when registration ends.
    private void reset() {
        if (spring != null) position = spring.target();
        scope = null;
        owner = null;
        spring = null;
        lastSpec = null;
        last = Long.MIN_VALUE;
    }

    /// Only moving values request presentation frames.
    @Override public boolean isActive() { return spring != null; }

    /// Advances on the presentation clock and invalidates after reactive propagation.
    @Override public void tick(long now) {
        var widget = owner;
        if (widget == null || spring == null) return;
        float dt = last == Long.MIN_VALUE ? 1f / 60f : Math.max(0L, now - last) * 1e-9f;
        last = now;
        position = spring.advance(dt);
        if (spring.isAtRest() || reduced(widget)) snap(spring.target());
        var guard = widget.mountGuard();
        widget.runtime().scheduleAfterCommit(() -> {
            if (!guard.isAlive()) return;
            if (revision != null) revision.inc();
            widget.markDirty(domain);
        });
    }
}
