package org.glavo.oruto.theme.material3.component;

import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;

/// Reactive collapse and overlap state shared between {@link M3TopAppBarWidget} and
/// {@link M3TopAppBarScrollBehavior}.
@NotNullByDefault
public final class M3TopAppBarScrollState {
    /// Scroll distance in dp across which tonal surface-tint elevation saturates.
    private static final float OVERLAP_RANGE_DP = 64f;

    /// Negative or zero lower bound for {@link #heightOffset}.
    private final FloatSignal heightOffsetLimit;
    /// Current vertical bar collapse offset in {@code [heightOffsetLimit, 0]}.
    private final FloatSignal heightOffset;
    /// Accumulated content scroll offset driving tonal elevation tint.
    private final FloatSignal contentOffset;

    /// Creates a fully expanded state with zero offset limit.
    public M3TopAppBarScrollState() {
        this(0f, 0f, 0f);
    }

    /// Creates a state initialized with explicit limit, height offset, and content offset.
    public M3TopAppBarScrollState(float heightOffsetLimit, float heightOffset, float contentOffset) {
        float limit = Math.min(0f, heightOffsetLimit);
        this.heightOffsetLimit = Signal.ofFloat(limit);
        this.heightOffset = Signal.ofFloat(Math.clamp(heightOffset, limit, 0f));
        this.contentOffset = Signal.ofFloat(Math.max(0f, contentOffset));
    }

    /// Maximum collapse distance (negative or zero in dp), subscribing reactively.
    public float heightOffsetLimit() {
        return heightOffsetLimit.get();
    }

    /// Maximum collapse distance without subscribing.
    public float peekHeightOffsetLimit() {
        return heightOffsetLimit.peek();
    }

    /// Updates the negative-or-zero collapse limit and clamps {@link #heightOffset()}.
    public void heightOffsetLimit(float value) {
        float limit = Math.min(0f, value);
        heightOffsetLimit.set(limit);
        float clamped = Math.clamp(heightOffset.peek(), limit, 0f);
        if (clamped != heightOffset.peek()) {
            heightOffset.set(clamped);
        }
    }

    /// Current vertical collapse offset in {@code [heightOffsetLimit, 0]}, subscribing reactively.
    public float heightOffset() {
        return heightOffset.get();
    }

    /// Current vertical collapse offset without subscribing.
    public float peekHeightOffset() {
        return heightOffset.peek();
    }

    /// Sets the vertical collapse offset clamped into {@code [heightOffsetLimit, 0]}.
    public void heightOffset(float value) {
        heightOffset.set(Math.clamp(value, heightOffsetLimit.peek(), 0f));
    }

    /// Accumulated content scroll offset in dp, subscribing reactively.
    public float contentOffset() {
        return contentOffset.get();
    }

    /// Accumulated content scroll offset without subscribing.
    public float peekContentOffset() {
        return contentOffset.peek();
    }

    /// Sets the accumulated content scroll offset (clamped non-negative).
    public void contentOffset(float value) {
        contentOffset.set(Math.max(0f, value));
    }

    /// Reactive signal exposing the collapse offset limit.
    public ReadableFloatSignal heightOffsetLimitSignal() {
        return heightOffsetLimit;
    }

    /// Reactive signal exposing the current collapse offset.
    public ReadableFloatSignal heightOffsetSignal() {
        return heightOffset;
    }

    /// Reactive signal exposing the accumulated content scroll offset.
    public ReadableFloatSignal contentOffsetSignal() {
        return contentOffset;
    }

    /// Normalized collapse progress in {@code [0, 1]} ({@code 0} = expanded, {@code 1} = collapsed).
    public float collapsedFraction() {
        float limit = heightOffsetLimit.get();
        float offset = heightOffset.get();
        return limit >= 0f ? 0f : Math.clamp(offset / limit, 0f, 1f);
    }

    /// Normalized collapse progress without subscribing.
    public float peekCollapsedFraction() {
        float limit = heightOffsetLimit.peek();
        return limit >= 0f ? 0f : Math.clamp(heightOffset.peek() / limit, 0f, 1f);
    }

    /// Normalized content overlap progress in {@code [0, 1]} driving tonal surface-tint elevation.
    public float overlappedFraction() {
        return Math.clamp(contentOffset.get() / OVERLAP_RANGE_DP, 0f, 1f);
    }

    /// Normalized content overlap progress without subscribing.
    public float peekOverlappedFraction() {
        return Math.clamp(contentOffset.peek() / OVERLAP_RANGE_DP, 0f, 1f);
    }

    /// Resets collapse and content offsets back to zero.
    public void reset() {
        heightOffset.set(0f);
        contentOffset.set(0f);
    }
}
