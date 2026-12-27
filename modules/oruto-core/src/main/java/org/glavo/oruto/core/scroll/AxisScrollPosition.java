package org.glavo.oruto.core.scroll;

import java.time.Duration;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UiRuntime;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

/// A viewport-owned position reading live geometry without reactive writes during layout.
@SuppressWarnings("exports")
@NotNullByDefault
public final class AxisScrollPosition implements ScrollPosition {
    /// Animated seek supplied by the viewport.
    @FunctionalInterface
    @NotNullByDefault
    public interface ScrollAnimator {
        /// Seeks over the requested duration.
        void animateTo(double target, Duration duration);
    }

    /// Optional visual stretch supplied by the driver.
    private @Nullable DoubleSupplier overscroll;
    /// Optional animated seek supplied by the driver.
    private @Nullable ScrollAnimator animator;

    /// Binds visual offsets and animated seeks without changing logical metrics.
    public void bindDriver(DoubleSupplier overscroll, ScrollAnimator animator) {
        this.overscroll = overscroll;
        this.animator = animator;
    }

    /// Signed visual stretch beyond a boundary.
    @Override public double overscroll() { return overscroll == null ? 0 : overscroll.getAsDouble(); }

    /// Requires a finite destination and a nonnegative duration.
    static void checkAnimation(double offset, Duration duration) {
        if (duration.isNegative() || !Double.isFinite(offset)) throw new IllegalArgumentException("Invalid scroll animation");
    }

    /// Detached or instantaneous seeks follow normal programmatic positioning rules.
    @Override public void animateTo(double offset, Duration duration) {
        checkAnimation(offset, duration);
        if (runtime == null || animator == null || duration.isZero()) jumpTo(offset);
        else animator.animateTo(offset, duration);
    }

    /// Direction of travel.
    private final ScrollAxis axis;
    /// Logical coordinate and limits supplied by the owner.
    private final DoubleSupplier offset, min, max;
    /// Visible and total lengths.
    private final DoubleSupplier viewport, content;
    /// Normal programmatic seek.
    private final DoubleConsumer jump;
    /// Writer for the current mount.
    private @Nullable UiRuntime runtime;
    /// Optional application handle retained across mounts.
    private @Nullable ScrollController controller;
    /// Allocated on first observation.
    private @Nullable Signal<ScrollMetrics> signal;
    /// Whether this mount already has a pending publication.
    private boolean publishScheduled;

    /// Binds the axis to the owning viewport's geometry and seek operation.
    public AxisScrollPosition(ScrollAxis axis, DoubleSupplier offset, DoubleSupplier min, DoubleSupplier max,
                              DoubleSupplier viewport, DoubleSupplier content, DoubleConsumer jump) {
        this.axis = axis;
        this.offset = offset;
        this.min = min;
        this.max = max;
        this.viewport = viewport;
        this.content = content;
        this.jump = jump;
    }

    /// Direction of travel.
    @Override public ScrollAxis axis() { return axis; }

    /// Logical document coordinate.
    @Override public double offset() { return offset.getAsDouble(); }

    /// Leading limit.
    @Override public double minScrollExtent() { return min.getAsDouble(); }

    /// Trailing limit.
    @Override public double maxScrollExtent() { return max.getAsDouble(); }

    /// Visible length.
    @Override public double viewportExtent() { return viewport.getAsDouble(); }

    /// Total document length.
    @Override public double contentExtent() { return content.getAsDouble(); }

    /// Delegates to the owner's normal mutation path.
    @Override public void jumpTo(double value) { jump.accept(value); }

    /// Replaces the controller, attaching immediately for a mounted viewport.
    public void controller(@Nullable ScrollController next) {
        if (controller == next) return;
        if (runtime != null) {
            if (next != null) next.attach(this);
            if (controller != null) controller.detach(this);
        }
        controller = next;
    }

    /// Initializes the plain offset before first layout without issuing a mounted mutation.
    public void mount(UiRuntime writer, DoubleConsumer initialize) {
        runtime = writer;
        if (controller != null) controller.attach(this, initialize);
        notifyMetricsChanged();
    }

    /// Releases the live attachment and cancels outstanding publication for this mount.
    public void unmount() {
        if (controller != null) controller.detach(this);
        resetPendingPublication();
        runtime = null;
    }

    /// Allows publication to be retried after the writer discards a failed commit's callbacks.
    public void resetPendingPublication() { publishScheduled = false; }

    /// Current writer for controller binding notifications.
    @Nullable UiRuntime runtime() { return runtime; }

    /// Whether the writer currently prohibits signal updates.
    static boolean defer(@Nullable UiRuntime writer) {
        return writer != null && switch (writer.currentPhase()) {
            case IDLE, EVENT_BATCH, POST_COMMIT_EFFECTS -> false;
            default -> true;
        };
    }

    /// Observes committed geometry and immediate external seeks.
    @Override public ReadableSignal<ScrollMetrics> metricsSignal() {
        if (signal == null) signal = Signal.of(metrics());
        return signal;
    }

    /// Coalesces geometry adjustments until the writer permits reactive updates.
    public void notifyMetricsChanged() {
        if (signal == null || publishScheduled) return;
        var current = metrics();
        if (current.equals(signal.peek())) return;
        if (runtime != null && defer(runtime)) {
            publishScheduled = true;
            runtime.scheduleAfterCommit(() -> {
                publishScheduled = false;
                notifyMetricsChanged();
            });
        } else {
            signal.set(current);
        }
    }
}
