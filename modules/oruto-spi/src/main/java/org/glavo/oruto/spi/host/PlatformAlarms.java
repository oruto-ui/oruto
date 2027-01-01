package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.PriorityQueue;

/// Platform-thread alarm storage for hosts that block in a native or Java wait.
@NotNullByDefault
public final class PlatformAlarms {
    /// Queue ordered by absolute monotonic time.
    private final PriorityQueue<Alarm> queue = new PriorityQueue<>();
    /// Insertion order for callbacks with the same deadline.
    private long sequence;
    /// Number of cancelled entries awaiting removal.
    private int dead;

    /// A pending one-shot callback. Clearing the task also releases its captures.
    @NotNullByDefault
    private final class Alarm implements Comparable<Alarm>, Runnable {
        /// Host timestamp.
        private final long due;
        /// Position among alarms scheduled for the same time.
        private final long order = sequence++;
        /// Null after dispatch or cancellation.
        private @Nullable Runnable task;

        /// Reserves the empty-queue sentinel.
        private Alarm(long due, Runnable task) {
            this.due = Math.min(due, Long.MAX_VALUE - 1);
            this.task = Objects.requireNonNull(task);
        }

        /// Delivers alarms in deadline order, breaking ties by insertion order.
        @Override public int compareTo(Alarm other) {
            int result = Long.compare(due, other.due);
            return result != 0 ? result : Long.compare(order, other.order);
        }

        /// Cancels without searching for the entry.
        @Override public void run() {
            if (task == null) return;
            task = null;
            if (++dead > 16 && dead >= queue.size() - dead) {
                queue.removeIf(alarm -> alarm.task == null);
                dead = 0;
            }
        }
    }

    /// Creates an empty platform-thread queue.
    public PlatformAlarms() {}

    /// Returns a cancellation action for the callback.
    public Runnable add(long due, Runnable task) {
        var alarm = new Alarm(due, task);
        queue.add(alarm);
        return alarm;
    }

    /// Earliest live timestamp, or [Long#MAX_VALUE] for an indefinite wait.
    public long first() {
        while (!queue.isEmpty() && queue.element().task == null) {
            queue.remove();
            dead--;
        }
        return queue.isEmpty() ? Long.MAX_VALUE : queue.element().due;
    }

    /// Removes one due task, allowing the caller to check exit between callbacks.
    public @Nullable Runnable pollDue(long now) {
        if (first() > now || queue.isEmpty()) return null;
        var alarm = queue.remove();
        var task = alarm.task;
        alarm.task = null;
        return task;
    }

    /// Remaining nanoseconds, saturating on subtraction overflow. Negative means indefinite.
    public long waitNanos(long now) {
        long due = first();
        if (due == Long.MAX_VALUE) return -1;
        if (due <= now) return 0;
        long wait = due - now;
        return wait < 0 ? Long.MAX_VALUE : wait;
    }

    /// Restricts a millisecond timeout to the next alarm, rounding fractional waits up.
    public int limitTimeout(int timeout, long now) {
        long wait = waitNanos(now);
        if (wait < 0) return timeout;
        int millis = (int) Math.min(Integer.MAX_VALUE, Math.ceilDiv(wait, 1_000_000L));
        return timeout < 0 ? millis : Math.min(timeout, millis);
    }

    /// Drops outstanding callbacks on host shutdown.
    public void clear() {
        for (var alarm : queue) alarm.task = null;
        queue.clear();
        dead = 0;
    }
}
