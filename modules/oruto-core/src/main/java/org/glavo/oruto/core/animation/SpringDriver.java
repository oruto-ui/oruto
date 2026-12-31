package org.glavo.oruto.core.animation;

import java.util.Objects;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable zero-idle scalar spring driver bound to a {@link Widget}'s mount lifetime.
///
/// Detaches its {@link FrameTicker} immediately when settled, snapped, or unmounted, and honors
/// {@link Environment#REDUCED_MOTION} (plus any optional theme-specific motion check).
@NotNullByDefault
public final class SpringDriver implements FrameTicker {
    /// Dirty domain invalidated after each spring tick.
    private final DirtyDomain domain;
    /// Optional predicate extending reduced-motion checks (for example theme motion schemes).
    private final @Nullable Predicate<Environment> extraReducedMotion;
    /// Optional callback invoked on the UI thread after each tick updates position.
    private @Nullable Runnable onStep;
    /// Optional invalidation counter for reactive style bindings.
    private @Nullable IntSignal revision;
    /// Current position, initially unspecified ({@code Float.NaN}).
    private float position = Float.NaN;
    /// Active spring oscillator while running.
    private @Nullable SpringState spring;
    /// Last spring specification used to start or retarget the oscillator.
    private @Nullable SpringSpec lastSpec;
    /// Child scope owning the active {@link FrameTicker} registration.
    private @Nullable EffectScope scope;
    /// Owning mounted widget while running.
    private @Nullable Widget owner;
    /// Previous monotonic frame timestamp in nanoseconds.
    private long lastTimeNanos = Long.MIN_VALUE;

    /// Creates a paint-only spring driver.
    public SpringDriver() {
        this(DirtyDomain.PAINT, null);
    }

    /// Creates a spring driver invalidating {@code domain}.
    public SpringDriver(DirtyDomain domain) {
        this(domain, null);
    }

    /// Creates a spring driver invalidating {@code domain} with an optional extra reduced-motion check.
    public SpringDriver(DirtyDomain domain, @Nullable Predicate<Environment> extraReducedMotion) {
        this.domain = Objects.requireNonNull(domain, "domain");
        this.extraReducedMotion = extraReducedMotion;
    }

    /// Registers an optional callback invoked after each spring step (outside reactive propagation).
    public SpringDriver onStep(@Nullable Runnable listener) {
        this.onStep = listener;
        return this;
    }

    /// Samples the spring inside a reactive style binding, animating smoothly toward {@code target}.
    public float bind(Widget widget, float target, SpringSpec spec) {
        if (revision == null) revision = Signal.ofInt(0);
        revision.get();
        return animateTo(widget, target, spec);
    }

    /// Retargets smoothly toward {@code target} preserving current velocity; snaps when unmounted or reduced-motion.
    public float animateTo(Widget widget, float target, SpringSpec spec) {
        Objects.requireNonNull(widget, "widget");
        Objects.requireNonNull(spec, "spec");
        float initialVelocity = spring == null ? 0f : spring.velocity();
        return animateTo(widget, target, initialVelocity, spec);
    }

    /// Retargets toward {@code target} with explicit {@code initialVelocity}; snaps when unmounted or reduced-motion.
    public float animateTo(Widget widget, float target, float initialVelocity, SpringSpec spec) {
        Objects.requireNonNull(widget, "widget");
        Objects.requireNonNull(spec, "spec");
        if (Float.isNaN(position) || !widget.isMounted() || isReduced(widget)) {
            snap(target);
            lastSpec = spec;
            return position;
        }
        boolean unchanged = spring == null
                ? position == target && initialVelocity == 0f
                : spring.target() == target && spec.equals(lastSpec) && spring.velocity() == initialVelocity;
        if (!unchanged) {
            spring = new SpringState(spec, position, initialVelocity, target);
            lastSpec = spec;
            if (spring.isAtRest()) {
                snap(target);
            } else if (scope == null) {
                owner = widget;
                scope = widget.mountScope().childScope();
                scope.onDispose(this::reset);
                widget.runtime().addTicker(scope, this);
            } else {
                widget.runtime().notifyTickerActive();
            }
        }
        return position;
    }

    /// Immediately jumps to {@code value} and stops any active ticker.
    public void snap(float value) {
        if (scope != null) {
            var active = scope;
            scope = null;
            active.close();
        } else {
            reset();
        }
        position = value;
    }

    /// Stops any active ticker keeping the current sampled position.
    public void stop() {
        float current = Float.isNaN(position) ? 0f : position;
        if (scope != null) {
            var active = scope;
            scope = null;
            active.close();
        }
        spring = null;
        owner = null;
        lastSpec = null;
        lastTimeNanos = Long.MIN_VALUE;
        position = current;
    }

    /// Clears all state and detaches any active ticker before reuse.
    public void detach() {
        snap(Float.NaN);
    }

    /// Current sampled position (0 before initialization), snapping if reduced-motion turned on.
    public float value() {
        if (spring != null && (owner == null || !owner.isMounted() || isReduced(owner))) {
            snap(spring.target());
        }
        return Float.isNaN(position) ? 0f : position;
    }

    /// Current signed velocity in units per second.
    public float velocity() {
        return spring == null ? 0f : spring.velocity();
    }

    /// Whether an active spring animation is currently running.
    public boolean isRunning() {
        return spring != null && owner != null && owner.isMounted();
    }

    /// Whether animations are suppressed for {@code widget}.
    private boolean isReduced(Widget widget) {
        return !widget.animationsEnabled()
                || (extraReducedMotion != null && extraReducedMotion.test(widget.environment()));
    }

    /// Releases ticker references and settles position at the spring target when disposed.
    private void reset() {
        if (spring != null) position = spring.target();
        scope = null;
        owner = null;
        spring = null;
        lastSpec = null;
        lastTimeNanos = Long.MIN_VALUE;
    }

    /// Only actively moving springs with enabled animations request presentation frames.
    @Override
    public boolean isActive() {
        return spring != null && owner != null && owner.isMounted() && !isReduced(owner);
    }

    /// Advances the spring on the presentation clock and schedules invalidation after reactive propagation.
    @Override
    public void tick(long frameTimeNanos) {
        var widget = owner;
        var activeSpring = spring;
        if (widget == null || activeSpring == null) return;
        if (isReduced(widget)) {
            snap(activeSpring.target());
        } else {
            float dt = lastTimeNanos == Long.MIN_VALUE ? 1f / 60f
                    : Math.min(0.05f, Math.max(0L, frameTimeNanos - lastTimeNanos) * 1e-9f);
            lastTimeNanos = frameTimeNanos;
            position = activeSpring.advance(dt);
            if (activeSpring.isAtRest() || isReduced(widget)) {
                snap(activeSpring.target());
            }
        }
        var guard = widget.mountGuard();
        var step = onStep;
        widget.runtime().scheduleAfterCommit(() -> {
            if (!guard.isAlive()) return;
            if (revision != null) revision.inc();
            if (step != null) step.run();
            widget.markDirty(domain);
        });
    }
}
