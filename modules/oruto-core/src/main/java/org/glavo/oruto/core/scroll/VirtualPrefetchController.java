package org.glavo.oruto.core.scroll;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared direction-aware window calculator, velocity estimator, hit tracker, and coalesced deferred
/// prefetch scheduler used by {@code VirtualListWidget}, {@code SliverViewportWidget}, and {@code VirtualTableWidget}.
@NotNullByDefault
public final class VirtualPrefetchController {
    /// Computed visible, retention, and prefetch extents for a single layout pass.
    @NotNullByDefault
    public record PrefetchWindow(
            double visibleStart,
            double visibleEnd,
            double leadingKeepStart,
            double trailingKeepEnd,
            double prefetchStart,
            double prefetchEnd,
            int direction
    ) {}

    /// Movement deadzone in logical units before flipping travel direction.
    private static final double REVERSAL_DEADZONE_DP = 2.0;
    /// Idle gap in nanoseconds after which smoothed velocity decays back to zero.
    private static final long VELOCITY_DECAY_NANOS = 120_000_000L;
    /// Upper clamp on instantaneous scroll velocity (dp/s) to prevent spikes on tiny frame intervals.
    private static final double MAX_INSTANT_VELOCITY = 20_000.0;

    /// Active prefetch policy.
    private VirtualPrefetchPolicy policy = VirtualPrefetchPolicy.DISABLED;
    /// Last observed scroll offset, or {@link Double#NaN} before the first sample.
    private double lastOffset = Double.NaN;
    /// Frame timestamp of the last scroll observation in nanoseconds.
    private long lastNanos = Long.MIN_VALUE;
    /// Exponentially smoothed scroll velocity in dp/s.
    private double velocityDpPerSec;
    /// Active travel direction (`+1` forward, `-1` backward).
    private int direction = 1;
    /// Whether an initial non-zero scroll delta has established travel direction.
    private boolean directionInitialized;
    /// Whether a deferred prefetch runnable is currently queued.
    private boolean pendingDeferred;
    /// Whether the current layout pass was triggered by a deferred prefetch turn.
    private boolean inDeferredPrefetch;
    /// Keys realized during deferred prefetch passes and not yet entered into the visible range.
    private final Set<Object> prefetchedKeys = new HashSet<>();
    /// Cumulative telemetry counters.
    private long prefetchedSlots;
    private long prefetchHits;
    private long directionReversals;
    private long deferredPasses;

    /// Creates a controller initially set to {@link VirtualPrefetchPolicy#DISABLED}.
    public VirtualPrefetchController() {}

    /// Returns the active prefetch policy.
    public VirtualPrefetchPolicy policy() {
        return policy;
    }

    /// Replaces the active prefetch policy, canceling any pending deferred work.
    public void policy(VirtualPrefetchPolicy next) {
        Objects.requireNonNull(next, "next");
        if (this.policy.equals(next)) return;
        this.policy = next;
        cancel();
        if (!next.enabled()) {
            prefetchedKeys.clear();
        }
    }

    /// Returns an immutable telemetry snapshot.
    public VirtualPrefetchStats stats() {
        return new VirtualPrefetchStats(prefetchedSlots, prefetchHits, directionReversals, deferredPasses);
    }

    /// Reports whether a deferred idle prefetch turn is currently queued.
    public boolean isDeferredPending() {
        return pendingDeferred;
    }

    /// Returns the current smoothed scroll velocity in dp/s.
    public double smoothedVelocityDpPerSec() {
        return velocityDpPerSec;
    }

    /// Returns the active travel direction (`+1` forward, `-1` backward).
    public int direction() {
        return direction;
    }

    /// Updates travel direction and smoothed scroll velocity using the host's deterministic frame clock.
    public void observeScroll(double newOffset, long nowNanos) {
        if (!Double.isFinite(newOffset)) return;
        if (!Double.isFinite(lastOffset)) {
            lastOffset = newOffset;
            lastNanos = nowNanos;
            return;
        }
        double delta = newOffset - lastOffset;
        long elapsed = lastNanos == Long.MIN_VALUE ? 0L : nowNanos - lastNanos;
        if (Math.abs(delta) < 1e-4) {
            if (elapsed > VELOCITY_DECAY_NANOS) {
                velocityDpPerSec = 0.0;
                lastNanos = nowNanos;
            }
            return;
        }
        if (elapsed > VELOCITY_DECAY_NANOS) {
            velocityDpPerSec = 0.0;
        } else if (elapsed > 0L) {
            double instant = Math.clamp(delta / (elapsed / 1_000_000_000.0), -MAX_INSTANT_VELOCITY, MAX_INSTANT_VELOCITY);
            velocityDpPerSec = velocityDpPerSec == 0.0 ? instant : velocityDpPerSec * 0.6 + instant * 0.4;
        }
        int nextDir = delta > 0.0 ? 1 : -1;
        if (!directionInitialized) {
            direction = nextDir;
            directionInitialized = true;
        } else if (Math.abs(delta) >= REVERSAL_DEADZONE_DP && nextDir != direction) {
            direction = nextDir;
            directionReversals++;
        }
        lastOffset = newOffset;
        lastNanos = nowNanos;
    }

    /// Computes symmetric (when disabled) or direction-biased asymmetric (when enabled) realization bounds.
    public PrefetchWindow computeWindow(double offset, float viewportExtent, float baseOverscan, double contentExtent) {
        double visStart = Math.max(0.0, offset);
        double clampedViewport = Math.max(0.0, viewportExtent);
        double contentLimit = Math.max(contentExtent, visStart);
        double visEnd = clampedViewport == 0.0 ? visStart : Math.max(visStart, visStart + clampedViewport);
        if (!policy.enabled()) {
            double start = Math.max(0.0, visStart - baseOverscan);
            double end = clampedViewport == 0.0 ? start : Math.min(Math.max(contentLimit, visEnd), offset + viewportExtent + baseOverscan);
            return new PrefetchWindow(visStart, visEnd, start, end, start, end, direction);
        }
        if (clampedViewport == 0.0) {
            return new PrefetchWindow(visStart, visStart, visStart, visStart, visStart, visStart, direction);
        }
        double forwardBoost = Math.min(
                policy.maxForwardExtentDp(),
                Math.max(baseOverscan, policy.forwardExtentDp() + Math.abs(velocityDpPerSec) * policy.velocityLookaheadSeconds()));
        double trailingRetain = policy.trailingExtentDp();
        double limit = Math.max(contentLimit, visEnd);
        double leadingStart;
        double trailingEnd;
        if (direction >= 0) {
            leadingStart = Math.max(0.0, visStart - trailingRetain);
            trailingEnd = Math.min(limit, visEnd + forwardBoost);
        } else {
            leadingStart = Math.max(0.0, visStart - forwardBoost);
            trailingEnd = Math.min(limit, visEnd + trailingRetain);
        }
        return new PrefetchWindow(visStart, visEnd, leadingStart, trailingEnd, leadingStart, trailingEnd, direction);
    }

    /// Consumes and clears the flag indicating the current layout pass was scheduled as deferred prefetch.
    public boolean consumeDeferredPass() {
        boolean was = inDeferredPrefetch;
        inDeferredPrefetch = false;
        return was;
    }

    /// Records a slot key newly materialized during a deferred prefetch turn.
    public void markPrefetched(Object key) {
        Objects.requireNonNull(key, "key");
        if (prefetchedKeys.add(key)) {
            prefetchedSlots++;
        }
    }

    /// Credits a prefetch hit when a previously prefetched key enters the visible viewport.
    public void recordVisibleHit(Object key) {
        if (prefetchedKeys.remove(key)) {
            prefetchHits++;
        }
    }

    /// Drops prefetched key markers that are no longer retained by the owning viewport.
    public void retainPrefetched(Predicate<Object> keep) {
        if (prefetchedKeys.isEmpty()) return;
        prefetchedKeys.removeIf(k -> !keep.test(k));
    }

    /// Schedules at most one coalesced deferred layout turn for off-screen prefetching.
    public void scheduleIdlePrefetch(Widget owner) {
        Objects.requireNonNull(owner, "owner");
        if (!policy.enabled() || pendingDeferred || !owner.isMounted() || !owner.isSubtreeActive()) {
            return;
        }
        pendingDeferred = true;
        var guard = owner.mountGuard();
        owner.runtime().scheduleDeferred(() -> {
            pendingDeferred = false;
            if (!guard.isAlive() || !owner.isSubtreeActive() || !policy.enabled()) {
                return;
            }
            inDeferredPrefetch = true;
            deferredPasses++;
            owner.markDirty(DirtyDomain.LAYOUT);
        });
    }

    /// Cancels any queued deferred prefetch turn without clearing cumulative telemetry.
    public void cancel() {
        pendingDeferred = false;
        inDeferredPrefetch = false;
    }

    /// Cancels pending work and clears ephemeral scroll/key tracking on unmount.
    public void reset() {
        cancel();
        prefetchedKeys.clear();
        lastOffset = Double.NaN;
        lastNanos = Long.MIN_VALUE;
        velocityDpPerSec = 0.0;
    }
}
