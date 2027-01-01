package org.glavo.oruto.example.launcher;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.UIRuntime;
import org.jetbrains.annotations.NotNullByDefault;

/// Frame clock scoped to a visible widget or to the lifetime of a background task.
@NotNullByDefault
final class LauncherClock implements FrameTicker {
    /// Writer used for signal mutations after frame publication.
    private final UIRuntime runtime;
    /// Discard callbacks for a page hidden during this frame.
    private final EffectScope scope;
    /// Whether the simulation still needs frames.
    private final BooleanSupplier running;
    /// Receives deltas in seconds.
    private final DoubleConsumer advance;
    /// Last active frame in nanoseconds.
    private long previous;

    /// Registers a clock that is removed on scope disposal.
    LauncherClock(UIRuntime runtime, EffectScope scope, BooleanSupplier running, DoubleConsumer advance) {
        this.runtime = runtime;
        this.scope = scope;
        this.running = running;
        this.advance = advance;
        runtime.addTicker(scope, this);
    }

    /// Pauses elapsed time while idle.
    @Override
    public boolean isActive() {
        boolean active = running.getAsBoolean();
        if (!active) previous = 0;
        return active;
    }

    /// Caps gaps caused by suspension.
    @Override
    public void tick(long frameTimeNanos) {
        double seconds = previous == 0 ? 1.0 / 60 : Math.clamp((frameTimeNanos - previous) * 1e-9, 0, 0.25);
        previous = frameTimeNanos;
        runtime.scheduleAfterCommit(() -> {
            if (!scope.isDisposed() && !scope.isPaused() && isActive()) advance.accept(seconds);
        });
    }
}
