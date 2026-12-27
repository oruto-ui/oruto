package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;

/// Counts consecutive presses on a logical key without allocating per sample.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ClickSequenceTracker {
    /// Maximum gap between consecutive presses.
    public static final Duration DEFAULT_TIMEOUT = Duration.ofMillis(400);
    /// Mouse and pen tolerance in logical pixels.
    public static final float DEFAULT_MOUSE_SLOP_DP = 6f;
    /// Direct contact tolerance in logical pixels.
    public static final float DEFAULT_TOUCH_SLOP_DP = 16f;

    /// Inclusive monotonic time limit.
    private final long timeoutNanos;
    /// Distance limits by device class.
    private final float mouseSlopDp, touchSlopDp;
    /// Most recent logical key.
    private @Nullable Object lastKey;
    /// Device class of the last press.
    private @Nullable PointerKind lastKind;
    /// Button that began the sequence.
    private int lastButton;
    /// Most recent press coordinates.
    private float lastX, lastY;
    /// Time range of the current sequence.
    private long firstTimestampNanos, lastTimestampNanos;
    /// Number of consecutive presses.
    private int count;

    /// Uses the default desktop and touch thresholds.
    public ClickSequenceTracker() {
        this(DEFAULT_TIMEOUT, DEFAULT_MOUSE_SLOP_DP, DEFAULT_TOUCH_SLOP_DP);
    }

    /// Requires a positive timeout and finite, nonnegative distance limits.
    public ClickSequenceTracker(Duration timeout, float mouseSlopDp, float touchSlopDp) {
        if (!timeout.isPositive()) throw new IllegalArgumentException("Nonpositive click timeout");
        try {
            timeoutNanos = timeout.toNanos();
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("Click timeout too large", overflow);
        }
        this.mouseSlopDp = GestureContacts.checkSlop(mouseSlopDp);
        this.touchSlopDp = GestureContacts.checkSlop(touchSlopDp);
    }

    /// Continues a matching sequence or starts a new one at count one.
    public int record(@Nullable Object key, PointerKind kind, int button, float x, float y, long timestampNanos) {
        Objects.requireNonNull(kind);
        long dt = timestampNanos - lastTimestampNanos;
        float slop = kind == PointerKind.TOUCH ? touchSlopDp : mouseSlopDp;
        if (count > 0 && Objects.equals(lastKey, key) && lastKind == kind && lastButton == button
                && dt >= 0 && dt <= timeoutNanos && Math.hypot(x - lastX, y - lastY) <= slop) {
            if (count < Integer.MAX_VALUE) count++;
        } else {
            count = 1;
            firstTimestampNanos = timestampNanos;
            lastKey = key;
            lastKind = kind;
            lastButton = button;
        }
        lastX = x;
        lastY = y;
        lastTimestampNanos = timestampNanos;
        return count;
    }

    /// Records a pointer sample for the given logical key.
    public int record(@Nullable Object key, PointerEvent event) {
        return record(key, event.kind(), event.button(), event.x(), event.y(), event.timestampNanos());
    }

    /// Current count, zero before the first press.
    public int count() { return count; }

    /// First timestamp in the current sequence.
    public long firstTimestampNanos() { return firstTimestampNanos; }

    /// Most recent timestamp in the current sequence.
    public long lastTimestampNanos() { return lastTimestampNanos; }

    /// Creates a retainable summary on demand.
    public ClickSequence sequence() {
        return count == 0 ? ClickSequence.NONE : new ClickSequence(count, firstTimestampNanos, lastTimestampNanos);
    }

    /// Forgets the sequence and releases its key.
    public void reset() {
        count = lastButton = 0;
        lastKey = null;
        lastKind = null;
        firstTimestampNanos = lastTimestampNanos = 0;
    }

    /// Forgets only a matching live key.
    public void resetIfKey(@Nullable Object key) {
        if (count != 0 && Objects.equals(lastKey, key)) reset();
    }
}
