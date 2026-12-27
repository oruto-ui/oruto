package org.glavo.oruto.core;

import org.glavo.oruto.base.reactive.EffectScope;
import org.jetbrains.annotations.NotNullByDefault;

import java.time.Duration;
import java.util.Objects;

/// One-shot UI tasks on an unscaled monotonic clock. All operations belong to the writer thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface DeadlineScheduler {
    /// Current monotonic timestamp in nanoseconds.
    long nowNanos();

    /// Schedules at an absolute timestamp. Equal deadlines run in registration order.
    DeadlineHandle scheduleAt(long deadlineNanos, Runnable action);

    /// Cancels the pending action when its scope is disposed.
    DeadlineHandle scheduleAt(EffectScope scope, long deadlineNanos, Runnable action);

    /// Schedules after a nonnegative delay.
    default DeadlineHandle scheduleAfter(Duration delay, Runnable action) {
        return scheduleAt(after(delay), Objects.requireNonNull(action));
    }

    /// Schedules after a nonnegative delay for the remaining lifetime of the scope.
    default DeadlineHandle scheduleAfter(EffectScope scope, Duration delay, Runnable action) {
        return scheduleAt(Objects.requireNonNull(scope), after(delay), Objects.requireNonNull(action));
    }

    /// Saturates oversized delays below the empty-queue sentinel.
    private long after(Duration delay) {
        if (delay.isNegative()) throw new IllegalArgumentException("Negative deadline delay");
        long now = nowNanos();
        try {
            return Math.min(Long.MAX_VALUE - 1, Math.addExact(now, delay.toNanos()));
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE - 1;
        }
    }
}
