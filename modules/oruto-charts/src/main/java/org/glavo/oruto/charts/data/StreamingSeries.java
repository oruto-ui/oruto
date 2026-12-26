package org.glavo.oruto.charts.data;

import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.scale.AxisRange;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Fixed-capacity primitive ring buffer emitting batched reactive revisions for real-time streaming charts.
@NotNullByDefault
public final class StreamingSeries {
    /// Backing X ring storage.
    private final double[] xRing;
    /// Backing Y ring storage.
    private final double[] yRing;
    /// Maximum number of retained points.
    private final int capacity;
    /// Index of the oldest retained element when {@link #size} is positive.
    private int head;
    /// Current number of valid elements ({@code 0 <= size <= capacity}).
    private int size;
    /// Reactive counter bumped once per mutation or batch.
    private final IntSignal revision = Signal.ofInt(0);

    /// Allocates a ring buffer holding at most {@code capacity} points.
    private StreamingSeries(int capacity) {
        if (capacity < 2) {
            throw new IllegalArgumentException("StreamingSeries capacity must be >= 2");
        }
        this.capacity = capacity;
        this.xRing = new double[capacity];
        this.yRing = new double[capacity];
    }

    /// Creates a new empty streaming series with the requested fixed capacity.
    public static StreamingSeries withCapacity(int capacity) {
        return new StreamingSeries(capacity);
    }

    /// Appends one point, overwriting the oldest sample when full, and increments {@link #revision()}.
    public void append(double x, double y) {
        if (size < capacity) {
            int idx = (head + size) % capacity;
            xRing[idx] = x;
            yRing[idx] = y;
            size++;
        } else {
            xRing[head] = x;
            yRing[head] = y;
            head = (head + 1) % capacity;
        }
        revision.inc();
    }

    /// Appends up to {@code count} points from parallel arrays in a single reactive notification.
    public void appendBatch(double[] xs, double[] ys, int count) {
        Objects.requireNonNull(xs, "xs");
        Objects.requireNonNull(ys, "ys");
        if (count < 0 || count > xs.length || count > ys.length) {
            throw new IllegalArgumentException("Invalid batch count: " + count);
        }
        if (count == 0) return;
        for (int i = 0; i < count; i++) {
            if (size < capacity) {
                int idx = (head + size) % capacity;
                xRing[idx] = xs[i];
                yRing[idx] = ys[i];
                size++;
            } else {
                xRing[head] = xs[i];
                yRing[head] = ys[i];
                head = (head + 1) % capacity;
            }
        }
        revision.inc();
    }

    /// Discards all buffered samples and increments {@link #revision()}.
    public void clear() {
        if (size == 0) return;
        head = 0;
        size = 0;
        revision.inc();
    }

    /// Current number of retained samples.
    public int size() { return size; }

    /// Maximum ring capacity.
    public int capacity() { return capacity; }

    /// Reactive revision counter incremented once per append, batch, or clear.
    public ReadableIntSignal revision() { return revision; }

    /// Returns the earliest retained X coordinate, or {@code NaN} when empty.
    public double earliestX() {
        return size == 0 ? Double.NaN : xRing[head];
    }

    /// Returns the latest retained X coordinate, or {@code NaN} when empty.
    public double latestX() {
        return size == 0 ? Double.NaN : xRing[(head + size - 1) % capacity];
    }

    /// Copies X samples in chronological order into an immutable {@link DoubleColumn}.
    public DoubleColumn snapshotX() {
        return DoubleColumn.ofUnsafe(copyOrdered(xRing));
    }

    /// Copies Y samples in chronological order into an immutable {@link DoubleColumn}.
    public DoubleColumn snapshotY() {
        return DoubleColumn.ofUnsafe(copyOrdered(yRing));
    }

    /// Computes a rolling X viewport covering {@code windowSpan} ending at {@link #latestX()}.
    public @Nullable AxisRange rollingWindowRange(double windowSpan) {
        if (size == 0 || !Double.isFinite(windowSpan) || !(windowSpan > 0.0)) return null;
        double earliest = earliestX();
        double latest = latestX();
        if (!Double.isFinite(earliest) || !Double.isFinite(latest)) return null;
        if (latest - earliest < windowSpan) {
            return new AxisRange(earliest, earliest + windowSpan);
        }
        return new AxisRange(latest - windowSpan, latest);
    }

    /// Linearizes a circular buffer into a freshly allocated ordered array using at most two array copies.
    private double[] copyOrdered(double[] ring) {
        if (size == 0) return new double[0];
        double[] out = new double[size];
        int tailLen = Math.min(size, capacity - head);
        System.arraycopy(ring, head, out, 0, tailLen);
        int wrapLen = size - tailLen;
        if (wrapLen > 0) {
            System.arraycopy(ring, 0, out, tailLen, wrapLen);
        }
        return out;
    }
}
