package org.glavo.oruto.test;

import java.time.Duration;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reproducible input distribution, virtual time range and assertion policy.
@SuppressWarnings("exports")
@NotNullByDefault
public record MonkeyConfig(long seed, int steps, int renderEvery, Duration minTimeStep, Duration maxTimeStep,
                           int clickWeight, int dragWeight, int moveWeight, int scrollWeight,
                           int keyWeight, int navigationWeight, int textInputWeight,
                           @Nullable Consumer<HeadlessTestPlatform> invariant) {
    /// Rejects empty distributions, invalid frame intervals and unrepresentable clock ranges.
    public MonkeyConfig {
        if (steps <= 0 || renderEvery <= 0) throw new IllegalArgumentException("Expected positive counts");
        if (minTimeStep.isNegative() || minTimeStep.compareTo(maxTimeStep) > 0
                || maxTimeStep.compareTo(Duration.ofNanos(Long.MAX_VALUE / steps)) > 0)
            throw new IllegalArgumentException("Invalid virtual time range");
        if ((clickWeight | dragWeight | moveWeight | scrollWeight | keyWeight | navigationWeight | textInputWeight) <= 0)
            throw new IllegalArgumentException("Expected nonnegative weights with a positive total");
    }

    /// Runs 250 actions with a frame every 25 steps.
    public static MonkeyConfig of(long seed) { return of(seed, 250); }

    /// Mixes pointer, keyboard, navigation and text actions at 4 to 32 ms intervals.
    public static MonkeyConfig of(long seed, int steps) {
        return new MonkeyConfig(seed, steps, 25, Duration.ofMillis(4), Duration.ofMillis(32),
                22, 14, 8, 14, 16, 18, 8, null);
    }

    /// Sets the number of generated actions.
    public MonkeyConfig withSteps(int count) {
        return new MonkeyConfig(seed, count, renderEvery, minTimeStep, maxTimeStep,
                clickWeight, dragWeight, moveWeight, scrollWeight, keyWeight, navigationWeight, textInputWeight, invariant);
    }

    /// Sets the frame interval. The last action always renders.
    public MonkeyConfig withRenderEvery(int interval) {
        return new MonkeyConfig(seed, steps, interval, minTimeStep, maxTimeStep,
                clickWeight, dragWeight, moveWeight, scrollWeight, keyWeight, navigationWeight, textInputWeight, invariant);
    }

    /// Sets the inclusive virtual time interval per action.
    public MonkeyConfig withTimeStep(Duration min, Duration max) {
        return new MonkeyConfig(seed, steps, renderEvery, min, max,
                clickWeight, dragWeight, moveWeight, scrollWeight, keyWeight, navigationWeight, textInputWeight, invariant);
    }

    /// Assigns relative action frequencies. Zero disables a category.
    public MonkeyConfig withWeights(int click, int drag, int move, int scroll, int key, int navigation, int text) {
        return new MonkeyConfig(seed, steps, renderEvery, minTimeStep, maxTimeStep,
                click, drag, move, scroll, key, navigation, text, invariant);
    }

    /// Installs an application assertion after each action.
    public MonkeyConfig withInvariant(@Nullable Consumer<HeadlessTestPlatform> check) {
        return new MonkeyConfig(seed, steps, renderEvery, minTimeStep, maxTimeStep,
                clickWeight, dragWeight, moveWeight, scrollWeight, keyWeight, navigationWeight, textInputWeight, check);
    }
}
