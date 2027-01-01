package org.glavo.oruto.spi.surface;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java frame-pacing wakeup coordinator shared by native and browser window surfaces.
///
/// Honors {@link FramePacingMode#ON_DEMAND_VSYNC}, {@link FramePacingMode#CAPPED}, and
/// {@link FramePacingMode#CONTINUOUS_VSYNC} without any FFM or platform dependencies.
@NotNullByDefault
public final class PacedWakeupController {
    /// Active frame pacing configuration.
    private volatile FramePacingConfig config = FramePacingConfig.DEFAULT;
    /// Pending explicit redraw request.
    private final AtomicBoolean redrawPending = new AtomicBoolean(false);
    /// Timestamp of the last delivered paint pass in {@link System#nanoTime()} units.
    private volatile long lastPaintNanos;
    /// Whether at least one paint has already been delivered.
    private volatile boolean hasPresented;

    /// Creates a wakeup controller initialized to {@link FramePacingConfig#DEFAULT}.
    public PacedWakeupController() {}

    /// Updates the active pacing configuration.
    public void setFramePacing(FramePacingConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /// Returns the active pacing configuration.
    public FramePacingConfig framePacing() {
        return config;
    }

    /// Returns the effective composition interval in nanoseconds for the supplied host display interval.
    public long compositionIntervalNanos(long defaultIntervalNanos) {
        return config.compositionIntervalNanos(Math.max(1L, defaultIntervalNanos));
    }

    /// Marks a redraw as pending and returns {@code true} only on the false-to-true transition
    /// so callers wake their event loop at most once per pending frame.
    public boolean requestWakeup() {
        return redrawPending.compareAndSet(false, true);
    }

    /// Returns whether a redraw request is currently pending without clearing it.
    public boolean isRedrawPending() {
        return redrawPending.get();
    }

    /// Reports whether the surface should deliver a paint callback at {@code nowNanos}.
    ///
    /// When {@code active} is {@code false}, no paint is delivered and any pending wakeup is preserved.
    /// In {@link FramePacingMode#CAPPED} mode, paints are rate-limited to {@link FramePacingConfig#maxFps()}.
    /// In {@link FramePacingMode#CONTINUOUS_VSYNC} mode, paints are driven without waiting for
    /// {@link #requestWakeup()} while still respecting one frame interval between paints.
    public boolean shouldPaintNow(long nowNanos, boolean active, long defaultIntervalNanos) {
        if (!active) return false;
        FramePacingConfig current = config;
        boolean continuous = current.mode() == FramePacingMode.CONTINUOUS_VSYNC;
        if (!continuous && !redrawPending.get()) return false;
        if ((current.mode() == FramePacingMode.CAPPED || continuous) && hasPresented) {
            long interval = current.compositionIntervalNanos(defaultIntervalNanos);
            if (nowNanos - lastPaintNanos < interval) {
                return false;
            }
        }
        return true;
    }

    /// Atomically consumes a pending wakeup (if ready) and records {@code nowNanos} as the paint timestamp.
    public boolean consumeIfReady(long nowNanos, boolean active, long defaultIntervalNanos) {
        if (!shouldPaintNow(nowNanos, active, defaultIntervalNanos)) return false;
        redrawPending.set(false);
        lastPaintNanos = nowNanos;
        hasPresented = true;
        return true;
    }

    /// Explicitly records a paint delivery timestamp.
    public void markPresented(long nowNanos) {
        lastPaintNanos = nowNanos;
        hasPresented = true;
    }

    /// Clears any pending wakeup request without updating the last paint timestamp.
    public void clearPending() {
        redrawPending.set(false);
    }

    /// Clears the recorded paint timestamp so the next frame renders immediately after a pacing change.
    public void resetPacingClock() {
        lastPaintNanos = 0L;
        hasPresented = false;
    }

    /// Computes the maximum event-loop wait timeout in milliseconds for pacing, or {@code -1L}
    /// when the loop may sleep indefinitely waiting for external input.
    public long nextWaitTimeoutMillis(long nowNanos, boolean active, long defaultIntervalNanos) {
        if (!active) return -1L;
        FramePacingConfig current = config;
        if (current.mode() == FramePacingMode.CONTINUOUS_VSYNC
                || (current.mode() == FramePacingMode.CAPPED && redrawPending.get())) {
            if (!hasPresented) return 0L;
            long remaining = current.compositionIntervalNanos(defaultIntervalNanos) - (nowNanos - lastPaintNanos);
            return remaining <= 0L ? 0L : Math.max(1L, (remaining + 999_999L) / 1_000_000L);
        }
        return redrawPending.get() ? 0L : -1L;
    }
}
