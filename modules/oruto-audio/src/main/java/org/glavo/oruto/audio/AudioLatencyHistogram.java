package org.glavo.oruto.audio;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;

/// Zero-allocation 64-bucket log2 callback duration histogram tracking count, max, and p99 snapshots.
@NotNullByDefault
final class AudioLatencyHistogram {
    /// Fixed log2 bucket counts updated only on the audio thread.
    private final long[] buckets = new long[64];
    /// Total callbacks recorded since the last reset.
    private final AtomicLong count = new AtomicLong();
    /// Peak callback duration in nanoseconds.
    private final AtomicLong maxNanos = new AtomicLong();
    /// Latest p99 duration upper-bound estimate readable from any thread.
    private volatile long p99SnapshotNanos;

    /// Resets all buckets and counters.
    void reset() {
        Arrays.fill(buckets, 0L);
        count.set(0L);
        maxNanos.set(0L);
        p99SnapshotNanos = 0L;
    }

    /// Returns the total recorded callback count.
    long count() {
        return count.get();
    }

    /// Returns the peak callback duration in nanoseconds.
    long maxNanos() {
        return maxNanos.get();
    }

    /// Returns the latest approximate p99 callback duration in nanoseconds.
    long p99Nanos() {
        return p99SnapshotNanos;
    }

    /// Records one callback duration on the audio thread without allocating.
    void record(long elapsedNanos) {
        long clamped = Math.max(0L, elapsedNanos);
        long total = count.incrementAndGet();
        long prevMax = maxNanos.get();
        while (clamped > prevMax && !maxNanos.compareAndSet(prevMax, clamped)) {
            prevMax = maxNanos.get();
        }
        int bucket = clamped <= 0L ? 0 : Math.min(63, 63 - Long.numberOfLeadingZeros(clamped));
        buckets[bucket]++;
        long target = (total * 99L + 99L) / 100L;
        long cumulative = 0L;
        long p99 = clamped;
        for (int b = 0; b < buckets.length; b++) {
            cumulative += buckets[b];
            if (cumulative >= target) {
                long upper = b >= 62 ? Long.MAX_VALUE : (1L << (b + 1));
                p99 = Math.min(maxNanos.get(), upper);
                break;
            }
        }
        p99SnapshotNanos = p99;
    }
}
