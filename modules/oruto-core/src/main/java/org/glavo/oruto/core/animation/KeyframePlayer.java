package org.glavo.oruto.core.animation;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.UIRuntime;
import org.jetbrains.annotations.NotNullByDefault;

/// Playback controller attaching a {@link KeyframeTimeline} to a {@link UIRuntime} with zero idle wakeups.
@NotNullByDefault
public final class KeyframePlayer<T> implements FrameTicker {
    /// Owning runtime driving frame ticks.
    private final UIRuntime runtime;
    /// Lifetime scope owning the ticker and optional trigger subscription.
    private final EffectScope scope;
    /// Immutable timeline being sampled.
    private final KeyframeTimeline<T> timeline;
    /// Reduced-motion check snapping playback directly to completion.
    private final BooleanSupplier reducedMotion;
    /// Reactive current assembled value.
    private final Signal<T> value;
    /// Whether playback is currently active.
    private boolean playing;
    /// Whether playback loops back to zero after reaching {@link KeyframeTimeline#totalDuration()}.
    private boolean repeating;
    /// Elapsed playback duration in nanoseconds.
    private long elapsedNanos;
    /// Timestamp of the previous frame tick, or {@link Long#MIN_VALUE} before the first tick.
    private long lastTickNanos = Long.MIN_VALUE;

    /// Creates and registers a stopped player initialized at {@code progress = 0}.
    public KeyframePlayer(UIRuntime runtime, EffectScope scope, KeyframeTimeline<T> timeline,
                          BooleanSupplier reducedMotion) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.timeline = Objects.requireNonNull(timeline, "timeline");
        this.reducedMotion = Objects.requireNonNull(reducedMotion, "reducedMotion");
        this.value = Signal.of(timeline.sample(0f));
        runtime.addTicker(scope, this);
        scope.onDispose(() -> playing = false);
    }

    /// Creates a player assuming normal motion (not reduced).
    public KeyframePlayer(UIRuntime runtime, EffectScope scope, KeyframeTimeline<T> timeline) {
        this(runtime, scope, timeline, () -> false);
    }

    /// Exposes the reactive sampled value signal.
    public ReadableSignal<T> valueSignal() {
        return value;
    }

    /// Returns the current sampled value without subscribing.
    public T currentValue() {
        return value.peek();
    }

    /// Reports whether playback is actively advancing frames.
    public boolean isPlaying() {
        return playing;
    }

    /// Starts one-shot playback from the beginning.
    public void play() {
        play(false);
    }

    /// Starts playback from the beginning, optionally looping.
    public void play(boolean repeat) {
        if (scope.isDisposed()) return;
        if (reducedMotion.getAsBoolean() || timeline.totalDurationNanos() == 0L) {
            playing = false;
            repeating = false;
            elapsedNanos = timeline.totalDurationNanos();
            lastTickNanos = Long.MIN_VALUE;
            value.set(timeline.sample(1f));
            return;
        }
        elapsedNanos = 0L;
        lastTickNanos = Long.MIN_VALUE;
        repeating = repeat;
        playing = true;
        value.set(timeline.sample(0f));
        runtime.notifyTickerActive();
    }

    /// Pauses playback at the current position.
    public void stop() {
        playing = false;
        lastTickNanos = Long.MIN_VALUE;
    }

    /// Stops playback and resets to {@code progress = 0}.
    public void reset() {
        playing = false;
        repeating = false;
        elapsedNanos = 0L;
        lastTickNanos = Long.MIN_VALUE;
        value.set(timeline.sample(0f));
    }

    /// Seeks immediately to normalized {@code progress} in `[0, 1]`.
    public void seek(float progress) {
        float clamped = Math.clamp(progress, 0f, 1f);
        elapsedNanos = Math.round(timeline.totalDurationNanos() * (double) clamped);
        lastTickNanos = Long.MIN_VALUE;
        value.set(timeline.sampleNanos(elapsedNanos));
    }

    /// Replays this timeline from zero whenever {@code trigger} changes after the initial seed.
    public KeyframePlayer<T> bindTrigger(ReadableSignal<?> trigger) {
        Objects.requireNonNull(trigger, "trigger");
        final boolean[] seeded = {false};
        scope.effect(() -> {
            trigger.get();
            if (!seeded[0]) {
                seeded[0] = true;
                return;
            }
            play(false);
        });
        return this;
    }

    /// Stays dormant (zero idle wakeups) whenever stopped or disposed.
    @Override
    public boolean isActive() {
        return playing && !scope.isDisposed();
    }

    /// Advances playback using monotonic frame timestamps.
    @Override
    public void tick(long frameTimeNanos) {
        if (!playing || scope.isDisposed()) {
            playing = false;
            return;
        }
        if (reducedMotion.getAsBoolean()) {
            play(false);
            return;
        }
        long dt = lastTickNanos == Long.MIN_VALUE ? 0L : Math.max(0L, frameTimeNanos - lastTickNanos);
        lastTickNanos = frameTimeNanos;
        elapsedNanos += dt;
        long total = timeline.totalDurationNanos();
        if (elapsedNanos >= total) {
            if (repeating && total > 0L) {
                elapsedNanos %= total;
                value.set(timeline.sampleNanos(elapsedNanos));
            } else {
                elapsedNanos = total;
                playing = false;
                lastTickNanos = Long.MIN_VALUE;
                value.set(timeline.sampleNanos(total));
            }
            return;
        }
        value.set(timeline.sampleNanos(elapsedNanos));
    }
}
