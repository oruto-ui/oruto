package org.glavo.oruto.core.task;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Delivery throttling policy for coalesced worker progress and message updates.
@NotNullByDefault
public sealed interface ProgressDeliveryPolicy permits
        ProgressDeliveryPolicy.CoalescedImmediate,
        ProgressDeliveryPolicy.FramePaced,
        ProgressDeliveryPolicy.MinInterval {

    /// Singleton policy committing coalesced progress immediately on the UI dispatcher.
    CoalescedImmediate COALESCED_IMMEDIATE = new CoalescedImmediate();

    /// Recommended default policy committing coalesced progress at most once per frame tick.
    FramePaced FRAME_PACED = new FramePaced();

    /// Dispatches coalesced updates immediately via the UI dispatcher (at most one queued runnable).
    @NotNullByDefault
    record CoalescedImmediate() implements ProgressDeliveryPolicy {}

    /// Commits coalesced updates at most once per {@code UIRuntime} frame tick with zero idle wakeups.
    @NotNullByDefault
    record FramePaced() implements ProgressDeliveryPolicy {}

    /// Delivers coalesced updates at most once per {@code interval}, flushing immediately on completion.
    ///
    /// @param interval strictly positive minimum delay between non-terminal UI commits
    @NotNullByDefault
    record MinInterval(Duration interval) implements ProgressDeliveryPolicy {
        /// Validates a non-null positive interval.
        public MinInterval {
            Objects.requireNonNull(interval, "interval");
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("Interval must be positive: " + interval);
            }
        }
    }

    /// Creates a {@link MinInterval} delivery policy.
    static MinInterval minInterval(Duration interval) {
        return new MinInterval(interval);
    }
}
