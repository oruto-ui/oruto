package org.glavo.oruto.spi.surface;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.IntRect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java base enforcing single-writer frame lease invariants, monotonic sequence tracking,
/// and dirty-rectangle bounds validation for platform software presenters.
@NotNullByDefault
public abstract class RetainedSoftwareFrameBase {
    /// Whether a caller currently holds the single-writer frame lease.
    private boolean leased;
    /// Current surface backing width in physical pixels.
    private int width;
    /// Current surface backing height in physical pixels.
    private int height;
    /// Monotonically increasing presented frame sequence number.
    private long sequence;
    /// Latest committed frame sequence number accepted during the active lease.
    private long pendingSequence;
    /// Whether the backing store must be repainted in full on the next lease.
    private boolean needsFullRepaint = true;

    /// Initializes an empty software frame backing store.
    protected RetainedSoftwareFrameBase() {}

    /// Returns whether a writer lease is currently active.
    public final boolean isLeased() {
        return leased;
    }

    /// Returns the active backing width in physical pixels.
    public final int width() {
        return width;
    }

    /// Returns the active backing height in physical pixels.
    public final int height() {
        return height;
    }

    /// Returns the most recently committed frame sequence number.
    public final long sequence() {
        return sequence;
    }

    /// Returns the candidate sequence number assigned to the currently active lease.
    protected final long pendingSequence() {
        return pendingSequence;
    }

    /// Returns whether the presenter requires a full-surface repaint on the next commit.
    public final boolean needsFullRepaint() {
        return needsFullRepaint;
    }

    /// Marks the retained buffer as requiring a full repaint on the next commit.
    public final void invalidateFullFrame() {
        needsFullRepaint = true;
    }

    /// Clears cached dimensions and marks the backing store for full repaint after hibernation/release.
    protected final void resetDimensions() {
        width = 0;
        height = 0;
        needsFullRepaint = true;
    }

    /// Advances the committed sequence counter to invalidate in-flight work from a prior mode.
    protected final void advanceSequence() {
        sequence++;
    }

    /// Public lease-state helper for surface classes that cannot extend {@link RetainedSoftwareFrameBase} directly.
    @NotNullByDefault
    public static final class LeaseState extends RetainedSoftwareFrameBase {
        /// Creates a fresh lease-state tracker.
        public LeaseState() {}

        /// Acquires the exclusive writer lease for {@code width} by {@code height}.
        public void begin(int width, int height) { beginLease(width, height); }

        /// Returns the candidate sequence number for the active lease.
        public long pending() { return pendingSequence(); }

        /// Commits the active lease without re-validating pre-clipped region rectangles.
        public long commit() { return commitLease(); }

        /// Aborts the active lease without advancing {@link #sequence()}.
        public void abort() { abortLease(); }
    }

    /// Validates dimensions and acquires the exclusive writer lease for a frame.
    protected final void beginLease(int width, int height) {
        if (leased) {
            throw new IllegalStateException("Software frame lease is already active");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Software frame dimensions must be positive: " + width + "x" + height);
        }
        if (this.width != width || this.height != height) {
            this.width = width;
            this.height = height;
            this.needsFullRepaint = true;
        }
        this.leased = true;
        this.pendingSequence = this.sequence + 1L;
    }

    /// Validates dirty rectangles against the leased frame dimensions and rejects empty or out-of-bounds rects.
    protected final void validateDirtyRects(@Nullable List<IntRect> dirtyRects) {
        if (dirtyRects == null || dirtyRects.isEmpty()) return;
        for (IntRect rect : dirtyRects) {
            Objects.requireNonNull(rect, "dirtyRect");
            if (rect.width() <= 0 || rect.height() <= 0) {
                throw new IllegalArgumentException("Dirty rect must be non-empty: " + rect);
            }
            if (rect.x() < 0 || rect.y() < 0
                    || (long) rect.x() + rect.width() > width
                    || (long) rect.y() + rect.height() > height) {
                throw new IllegalArgumentException(
                        "Dirty rect " + rect + " exceeds frame bounds " + width + "x" + height);
            }
        }
    }

    /// Marks the active lease as committed without re-validating caller-clipped regions, advancing {@link #sequence()}.
    protected final long commitLease() {
        if (!leased) {
            throw new IllegalStateException("No active software frame lease to commit");
        }
        leased = false;
        sequence = pendingSequence;
        needsFullRepaint = false;
        return sequence;
    }

    /// Marks the active lease as committed, advancing the monotonic sequence counter.
    protected final long commitLease(@Nullable List<IntRect> dirtyRects) {
        if (!leased) {
            throw new IllegalStateException("No active software frame lease to commit");
        }
        validateDirtyRects(dirtyRects);
        return commitLease();
    }

    /// Aborts the active writer lease without advancing {@link #sequence()}.
    protected final void abortLease() {
        leased = false;
    }
}
