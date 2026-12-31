package org.glavo.oruto.core.scroll;

import java.time.Duration;
import java.util.function.DoubleConsumer;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A single-axis application handle with at most one live viewport.
@NotNullByDefault
public final class ScrollController {
    /// Offset requested while detached.
    private double initialOffset;
    /// Current live attachment.
    private @Nullable ScrollPosition position;
    /// Mount generation captured when {@link #position} attached.
    private @Nullable MountId positionMount;
    /// Transactional handoff coordinator for widget-owned scroll positions.
    private final ControllerAttachment<ScrollPosition> attachment = new ControllerAttachment<>("ScrollController");
    /// Lazily observed attachment changes.
    private @Nullable MetricsView view;

    /// Starts at the document origin.
    public ScrollController() {}

    /// Starts at a finite logical offset.
    public ScrollController(double initialOffset) { jumpTo(initialOffset); }

    /// Whether commands currently reach a viewport.
    public boolean isAttached() { return position != null; }

    /// Returns the currently attached {@link ScrollableViewport}, or {@code null} if detached or non-viewport.
    public @Nullable ScrollableViewport attachedViewport() {
        return position != null && position.ownerWidget() instanceof ScrollableViewport viewport ? viewport : null;
    }

    /// The most recent detached seek.
    public double initialOffset() { return initialOffset; }

    /// Logical offset, falling back to the detached request.
    public double offset() { return position == null ? initialOffset : position.offset(); }

    /// Live geometry, or empty while detached.
    public ScrollMetrics metrics() { return position == null ? ScrollMetrics.EMPTY : position.metrics(); }

    /// Follows the committed metrics of the current attachment.
    public ReadableSignal<ScrollMetrics> metricsSignal() {
        if (view == null) view = new MetricsView();
        return view;
    }

    /// Observers subscribe to the binding and its current source independently.
    @NotNullByDefault
    private final class MetricsView implements ReadableSignal<ScrollMetrics> {
        /// Invalidates old dependencies when the owner changes.
        private final IntSignal revision = Signal.ofInt(0);

        /// Tracks changes to both the attachment and its metrics.
        @Override public ScrollMetrics get() {
            revision.get();
            return position == null ? ScrollMetrics.EMPTY : position.metricsSignal().get();
        }

        /// Reads the latest published geometry without subscribing.
        @Override public ScrollMetrics peek() {
            return position == null ? ScrollMetrics.EMPTY : position.metricsSignal().peek();
        }

        /// Defers lifecycle notifications made during structural work.
        void changed(ScrollPosition source) {
            @Nullable UIRuntime writer = source instanceof AxisScrollPosition axis ? axis.runtime() : null;
            if (writer != null && writer.isClosed()) return;
            if (writer != null && AxisScrollPosition.defer(writer)) writer.scheduleAfterCommit(revision::inc);
            else revision.inc();
        }
    }

    /// Attaches a live position, preserving an existing nonzero viewport seek.
    public void attach(ScrollPosition next) { attach(next, next::jumpTo); }

    /// Applies the initial request through the appropriate lifecycle path.
    void attach(ScrollPosition next, DoubleConsumer initialize) {
        if (position == next) return;
        @Nullable Widget nextOwner = next.ownerWidget();
        if (position != null) {
            ScrollPosition previous = position;
            @Nullable Widget prevOwner = previous.ownerWidget();
            if (nextOwner != null && prevOwner != null && nextOwner.isMounted() && prevOwner.isMounted()) {
                double prevInitial = initialOffset;
                @Nullable MountId prevMount = positionMount;
                attachment.attach(nextOwner, next, () -> {
                    position = previous;
                    positionMount = prevMount;
                    initialOffset = prevInitial;
                    if (view != null) view.changed(previous);
                });
                if (initialOffset != 0 && next.offset() == 0) initialize.accept(initialOffset);
                position = next;
                positionMount = nextOwner.mountId();
                if (view != null) view.changed(next);
                return;
            }
            throw new IllegalStateException("Scroll controller already attached");
        }
        if (nextOwner != null && nextOwner.isMounted()) {
            attachment.attach(nextOwner, next);
        }
        if (initialOffset != 0 && next.offset() == 0) initialize.accept(initialOffset);
        position = next;
        positionMount = nextOwner != null && nextOwner.isMounted() ? nextOwner.mountId() : null;
        if (view != null) view.changed(next);
    }

    /// Releases only a matching live position.
    public void detach(ScrollPosition current) {
        if (position != current) return;
        @Nullable Widget currentOwner = current.ownerWidget();
        if (currentOwner != null && positionMount != null) {
            attachment.detach(currentOwner, positionMount);
        }
        position = null;
        positionMount = null;
        if (view != null) view.changed(current);
    }

    /// Seeks now or supplies the next initial offset.
    public void jumpTo(double offset) {
        attachment.checkThread();
        if (!Double.isFinite(offset)) throw new IllegalArgumentException("Nonfinite offset");
        if (position == null) initialOffset = offset;
        else position.jumpTo(offset);
    }

    /// Animates an attached position or records the next initial offset.
    public void animateTo(double offset, Duration duration) {
        attachment.checkThread();
        AxisScrollPosition.checkAnimation(offset, duration);
        if (position == null) initialOffset = offset;
        else position.animateTo(offset, duration);
    }

    /// Returns all travel while detached.
    public double consumeDelta(double delta) {
        attachment.checkThread();
        if (!Double.isFinite(delta)) throw new IllegalArgumentException("Nonfinite scroll delta");
        return position == null ? delta : position.consumeDelta(delta);
    }

    /// Whether the attached viewport moved.
    public boolean scrollBy(double delta) { return consumeDelta(delta) != delta; }
}
