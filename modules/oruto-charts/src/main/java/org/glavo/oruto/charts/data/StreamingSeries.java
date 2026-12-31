package org.glavo.oruto.charts.data;

import java.util.Arrays;
import java.util.Objects;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.scale.AxisRange;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Fixed-capacity primitive ring buffer emitting batched reactive revisions for real-time streaming charts.
/// Supports chronological {@link StreamingUpdateMode#SHIFT} windows and in-place
/// {@link StreamingUpdateMode#SWEEP} oscilloscope traces with zero-copy slot accessors.
@NotNullByDefault
public final class StreamingSeries {
    /// Update mode governing wrap-around behavior and slot visibility.
    private final StreamingUpdateMode updateMode;
    /// Backing X ring storage.
    private final double[] xRing;
    /// Backing Y ring storage.
    private final double[] yRing;
    /// Maximum number of retained points.
    private final int capacity;
    /// Number of blank erased slots kept ahead of {@link #writeIndex} in {@link StreamingUpdateMode#SWEEP} mode.
    private final int gapSlots;
    /// Fixed X domain bounds when constructed with {@link #sweep(int, double, double, int)}.
    private final double fixedXMin;
    /// Fixed X domain upper bound for sweep traces.
    private final double fixedXMax;
    /// Whether X coordinates are fixed uniformly across slots.
    private final boolean uniformX;
    /// Index of the oldest retained element when {@link #size} is positive ({@code SHIFT} mode).
    private int head;
    /// Index of the most recently written slot ({@code -1} when empty).
    private int writeIndex = -1;
    /// Current number of valid/written elements ({@code 0 <= size <= capacity}).
    private int size;
    /// Monotonic count of samples written since construction or last {@link #clear()}.
    private long totalSamplesWritten;
    /// Monotonic counter incremented on every {@link #clear()} so incremental caches detect resets.
    private long clearEpoch;
    /// Reactive counter bumped once per mutation or batch.
    private final IntSignal revision = Signal.ofInt(0);

    /// Allocates a ring buffer holding at most {@code capacity} points.
    private StreamingSeries(StreamingUpdateMode updateMode, int capacity, int gapSlots,
                            boolean uniformX, double xMin, double xMax) {
        if (capacity < 2) {
            throw new IllegalArgumentException("StreamingSeries capacity must be >= 2");
        }
        if (updateMode == StreamingUpdateMode.SWEEP) {
            if (gapSlots < 0 || gapSlots >= capacity / 2) {
                throw new IllegalArgumentException("gapSlots must satisfy 0 <= gapSlots < capacity / 2: " + gapSlots);
            }
            if (!Double.isFinite(xMin) || !Double.isFinite(xMax) || !(xMax > xMin)) {
                throw new IllegalArgumentException("Invalid sweep X bounds: [" + xMin + ", " + xMax + "]");
            }
        }
        this.updateMode = Objects.requireNonNull(updateMode, "updateMode");
        this.capacity = capacity;
        this.gapSlots = updateMode == StreamingUpdateMode.SWEEP ? gapSlots : 0;
        this.uniformX = uniformX;
        this.fixedXMin = xMin;
        this.fixedXMax = xMax;
        this.xRing = new double[capacity];
        this.yRing = new double[capacity];
        if (updateMode == StreamingUpdateMode.SWEEP) {
            double span = xMax - xMin;
            for (int i = 0; i < capacity; i++) {
                xRing[i] = xMin + span * i / (capacity - 1);
                yRing[i] = Double.NaN;
            }
        }
    }

    /// Creates a new empty {@link StreamingUpdateMode#SHIFT} streaming series with the requested fixed capacity.
    public static StreamingSeries withCapacity(int capacity) {
        return new StreamingSeries(StreamingUpdateMode.SHIFT, capacity, 0, false, 0.0, capacity - 1.0);
    }

    /// Creates a {@link StreamingUpdateMode#SWEEP} circular trace spanning {@code [0, capacity - 1]}.
    public static StreamingSeries sweep(int capacity, int gapSlots) {
        return sweep(capacity, 0.0, capacity - 1.0, gapSlots);
    }

    /// Creates a {@link StreamingUpdateMode#SWEEP} circular trace with default erase gap {@code max(2, capacity / 25)}.
    public static StreamingSeries sweep(int capacity) {
        return sweep(capacity, 0.0, capacity - 1.0, Math.min(Math.max(2, capacity / 25), (capacity - 1) / 2));
    }

    /// Creates a {@link StreamingUpdateMode#SWEEP} circular trace with fixed uniform X coordinates in {@code [xMin, xMax]}.
    public static StreamingSeries sweep(int capacity, double xMin, double xMax, int gapSlots) {
        return new StreamingSeries(StreamingUpdateMode.SWEEP, capacity, gapSlots, true, xMin, xMax);
    }

    /// Appends one sample using its fixed slot X coordinate ({@link StreamingUpdateMode#SWEEP} only).
    public void appendY(double y) {
        if (updateMode != StreamingUpdateMode.SWEEP) {
            throw new IllegalStateException("appendY requires StreamingUpdateMode.SWEEP");
        }
        writeIndex = (writeIndex + 1) % capacity;
        yRing[writeIndex] = y;
        if (size < capacity) size++;
        totalSamplesWritten++;
        revision.inc();
    }

    /// Appends {@code count} samples using fixed slot X coordinates in a single reactive notification.
    public void appendYBatch(double[] ys, int count) {
        if (updateMode != StreamingUpdateMode.SWEEP) {
            throw new IllegalStateException("appendYBatch requires StreamingUpdateMode.SWEEP");
        }
        Objects.requireNonNull(ys, "ys");
        if (count < 0 || count > ys.length) {
            throw new IllegalArgumentException("Invalid batch count: " + count);
        }
        if (count == 0) return;
        for (int i = 0; i < count; i++) {
            writeIndex = (writeIndex + 1) % capacity;
            yRing[writeIndex] = ys[i];
            if (size < capacity) size++;
            totalSamplesWritten++;
        }
        revision.inc();
    }

    /// Appends one point, shifting in {@code SHIFT} mode or overwriting in place in {@code SWEEP} mode.
    public void append(double x, double y) {
        if (updateMode == StreamingUpdateMode.SWEEP) {
            writeIndex = (writeIndex + 1) % capacity;
            xRing[writeIndex] = x;
            yRing[writeIndex] = y;
            if (size < capacity) size++;
        } else if (size < capacity) {
            int idx = (head + size) % capacity;
            xRing[idx] = x;
            yRing[idx] = y;
            writeIndex = idx;
            size++;
        } else {
            xRing[head] = x;
            yRing[head] = y;
            writeIndex = head;
            head = (head + 1) % capacity;
        }
        totalSamplesWritten++;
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
            if (updateMode == StreamingUpdateMode.SWEEP) {
                writeIndex = (writeIndex + 1) % capacity;
                xRing[writeIndex] = xs[i];
                yRing[writeIndex] = ys[i];
                if (size < capacity) size++;
            } else if (size < capacity) {
                int idx = (head + size) % capacity;
                xRing[idx] = xs[i];
                yRing[idx] = ys[i];
                writeIndex = idx;
                size++;
            } else {
                xRing[head] = xs[i];
                yRing[head] = ys[i];
                writeIndex = head;
                head = (head + 1) % capacity;
            }
            totalSamplesWritten++;
        }
        revision.inc();
    }

    /// Discards all buffered samples and increments {@link #revision()} and {@link #clearEpoch()}.
    public void clear() {
        if (size == 0 && totalSamplesWritten == 0L) return;
        head = 0;
        writeIndex = -1;
        size = 0;
        totalSamplesWritten = 0L;
        clearEpoch++;
        if (updateMode == StreamingUpdateMode.SWEEP) {
            Arrays.fill(yRing, Double.NaN);
        }
        revision.inc();
    }

    /// Active ring buffer update mode.
    public StreamingUpdateMode updateMode() { return updateMode; }

    /// Current number of retained samples.
    public int size() { return size; }

    /// Maximum ring capacity.
    public int capacity() { return capacity; }

    /// Configured erase gap width in slots (zero in {@link StreamingUpdateMode#SHIFT} mode).
    public int gapSlots() { return gapSlots; }

    /// Index of the most recently written slot, or {@code -1} when empty.
    public int writeIndex() { return writeIndex; }

    /// Monotonic count of samples written since construction or last {@link #clear()}.
    public long totalSamplesWritten() { return totalSamplesWritten; }

    /// Monotonic reset counter incremented on every {@link #clear()}.
    public long clearEpoch() { return clearEpoch; }

    /// Returns whether X coordinates are fixed uniformly across slots.
    public boolean hasUniformX() { return uniformX; }

    /// Fixed minimum X domain bound for {@link StreamingUpdateMode#SWEEP} traces.
    public double fixedXMin() { return fixedXMin; }

    /// Fixed maximum X domain bound for {@link StreamingUpdateMode#SWEEP} traces.
    public double fixedXMax() { return fixedXMax; }

    /// Zero-copy slot X coordinate reader.
    public double xAtSlot(int slot) {
        return xRing[Objects.checkIndex(slot, capacity)];
    }

    /// Zero-copy slot Y coordinate reader.
    public double yAtSlot(int slot) {
        return yRing[Objects.checkIndex(slot, capacity)];
    }

    /// Reports whether {@code slot} holds a written sample outside the active sweep erase gap.
    public boolean isSlotVisible(int slot) {
        Objects.checkIndex(slot, capacity);
        if (size == 0) return false;
        if (updateMode == StreamingUpdateMode.SHIFT) {
            return slot < size;
        }
        if (size < capacity) {
            return slot <= writeIndex;
        }
        if (gapSlots == 0) return true;
        int ahead = Math.floorMod(slot - writeIndex - 1, capacity);
        return ahead >= gapSlots;
    }

    /// Reactive revision counter incremented once per append, batch, or clear.
    public ReadableIntSignal revision() { return revision; }

    /// Returns the earliest retained X coordinate, or {@code NaN} when empty.
    public double earliestX() {
        if (size == 0) return Double.NaN;
        return updateMode == StreamingUpdateMode.SWEEP ? xRing[0] : xRing[head];
    }

    /// Returns the latest retained X coordinate, or {@code NaN} when empty.
    public double latestX() {
        if (size == 0) return Double.NaN;
        return updateMode == StreamingUpdateMode.SWEEP ? xRing[writeIndex] : xRing[(head + size - 1) % capacity];
    }

    /// Copies X samples into an immutable {@link DoubleColumn}.
    public DoubleColumn snapshotX() {
        return DoubleColumn.ofUnsafe(updateMode == StreamingUpdateMode.SWEEP ? xRing.clone() : copyOrdered(xRing));
    }

    /// Copies Y samples into an immutable {@link DoubleColumn}.
    public DoubleColumn snapshotY() {
        return DoubleColumn.ofUnsafe(updateMode == StreamingUpdateMode.SWEEP ? yRing.clone() : copyOrdered(yRing));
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
