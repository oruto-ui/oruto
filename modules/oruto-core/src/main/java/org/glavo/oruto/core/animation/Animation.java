package org.glavo.oruto.core.animation;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.UiRuntime;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A manually stepped or runtime-bound playback clock. Groups own their child clocks.
@SuppressWarnings("exports")
@NotNullByDefault
public abstract sealed class Animation implements FrameTicker permits AnimationController, AnimationGroup {
    /// Natural duration at unit playback rate.
    private final long durationNanos;
    /// Optional owner for commit ticks and deferred cues.
    private @Nullable UiRuntime runtime;
    /// True after the bound scope closes.
    private boolean disposed;
    /// Controlling group for a dependent clock.
    private @Nullable Animation group;
    /// Requested playback state.
    private boolean playing;
    /// Whether the next active tick establishes a fresh time origin.
    private boolean starting;
    /// Last active tick timestamp.
    private long lastNanos;
    /// Position in the natural duration.
    private double elapsed;
    /// Signed time multiplier.
    private float rate = 1;

    /// Starts paused at the first frame.
    Animation(long durationNanos) {
        if (durationNanos <= 0) throw new IllegalArgumentException("Nonpositive animation duration");
        this.durationNanos = durationNanos;
    }

    /// Registers this clock for the lifetime of a UI scope. A clock can be bound only once.
    public final void bind(UiRuntime runtime, EffectScope scope) {
        requireStandalone();
        Objects.requireNonNull(runtime).checkThread();
        if (scope.isDisposed()) throw new IllegalStateException("Disposed animation scope");
        runtime.addTicker(scope, this);
        this.runtime = runtime;
        scope.onDispose(() -> {
            playing = false;
            disposed = true;
            this.runtime = null;
        });
    }

    /// Rejects dependent clocks and closed scopes.
    private void checkControl() {
        checkThread();
        if (disposed || group != null) throw new IllegalStateException("Inactive or grouped animation control");
    }

    /// Enforces single-writer access for bound clocks.
    final void checkThread() {
        if (runtime != null) runtime.checkThread();
        if (group != null) group.checkThread();
    }

    /// Only independently created clocks may be composed or bound.
    final void requireStandalone() {
        checkControl();
        if (runtime != null) throw new IllegalStateException("Animation already bound");
    }

    /// Resets the local time origin when transferring control to a group.
    final void joinGroup(Animation owner) {
        group = owner;
        playing = false;
        drive(0, owner, false);
    }

    /// Duration in nanoseconds before playback-rate scaling.
    public final long durationNanos() {
        return durationNanos;
    }

    /// Current playhead normalized to [0, 1].
    public final float fraction() {
        checkThread();
        return (float) (elapsed / durationNanos);
    }

    /// Returns the signed playback rate.
    public final float rate() {
        checkThread();
        return rate;
    }

    /// Starts or resumes, restarting from the opposite edge after completion.
    public final void play() {
        checkControl();
        if (playing) return;
        if (rate > 0 && elapsed >= durationNanos) drive(0, this, false);
        else if (rate < 0 && elapsed <= 0) drive(durationNanos, this, false);
        starting = playing = true;
        if (runtime != null && rate != 0) runtime.notifyTickerActive();
    }

    /// Stops requesting ticks without moving the playhead.
    public final void pause() {
        checkControl();
        playing = false;
    }

    /// Scrubs to a normalized position and dispatches all crossed cues.
    public final void seek(float fraction) {
        checkControl();
        Timeline.checkFraction(fraction);
        drive((double) fraction * durationNanos, this, true);
    }

    /// Negative rates play backwards. Zero suspends ticking until the rate changes.
    public final void setRate(float rate) {
        checkControl();
        if (!Float.isFinite(rate)) throw new IllegalArgumentException("Nonfinite playback rate");
        boolean resumed = this.rate == 0 && rate != 0;
        if (this.rate == 0) starting = true;
        this.rate = rate;
        if (resumed && playing && runtime != null) runtime.notifyTickerActive();
    }

    /// Whether this clock needs another frame.
    @Override
    public final boolean isActive() {
        checkThread();
        return playing && rate != 0;
    }

    /// Advances from a monotonic clock. The first tick after play or resume establishes the origin.
    @Override
    public final void tick(long frameTimeNanos) {
        if (!isActive()) return;
        if (starting) {
            starting = false;
            lastNanos = frameTimeNanos;
            return;
        }
        long delta = frameTimeNanos - lastNanos;
        if (delta < 0) throw new IllegalArgumentException("Nonmonotonic frame time");
        lastNanos = frameTimeNanos;
        double next = elapsed + delta * (double) rate;
        if (next >= durationNanos && rate > 0 || next <= 0 && rate < 0) playing = false;
        drive(next, this, true);
    }

    /// Projects the parent clock onto this animation's natural interval.
    final void drive(double time, Animation owner, boolean notify) {
        double previous = elapsed;
        elapsed = Math.clamp(time, 0, (double) durationNanos);
        if (elapsed != previous) sample(previous, elapsed, owner, notify);
    }

    /// Samples the updated position, optionally emitting crossing events.
    abstract void sample(double previous, double now, Animation owner, boolean notify);

    /// Runs standalone cues immediately and bound cues only after a successful commit.
    final void dispatch(Runnable action) {
        if (disposed) return;
        if (runtime == null) action.run();
        else runtime.scheduleAfterCommit(() -> {
            if (!disposed) action.run();
        });
    }
}
