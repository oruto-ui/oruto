package org.glavo.oruto.core.input;

import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DeadlineScheduler;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.InteractionHints;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;

/// Counts successive winning taps without keeping a pointer arena open between presses.
/// In exclusive mode an unrelated press reaching this recognizer commits the previous series immediately.
/// A matching press that loses arbitration cancels the series instead.
@NotNullByDefault
public final class SerialTapGestureRecognizer implements GestureRecognizer {
    /// Recognizes double taps with the default thresholds.
    public static SerialTapGestureRecognizer onDoubleTap(Consumer<SerialTapEvent> callback) {
        return builder().onDoubleTap(Objects.requireNonNull(callback)).build();
    }

    /// Configures callbacks and recognition thresholds.
    public static Builder builder() { return new Builder(); }

    /// Mutable configuration copied by each build.
    @NotNullByDefault
    public static final class Builder {
        /// Mouse and pen movement tolerance in logical units (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
        private float mouseSlopDp = Float.NaN;
        /// Touch movement tolerance in logical units (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
        private float touchSlopDp = Float.NaN;
        /// Maximum distance between mouse or pen taps (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
        private float multiTapMouseSlopDp = Float.NaN;
        /// Maximum distance between touch taps (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
        private float multiTapTouchSlopDp = Float.NaN;
        /// Maximum gap between release and the next press (`null` inherits {@link Environment#INTERACTION_HINTS}).
        private @Nullable Duration timeout;
        /// Number of taps that completes a series immediately.
        private int maxTaps = 2;
        /// Whether only the final count is reported.
        private boolean exclusive = false;
        /// Receives a committed count of two.
        private @Nullable Consumer<SerialTapEvent> onDoubleTap;
        /// Largest accepted pointer button.
        private int maxButton = 1;
        /// Arena tie-breaking priority.
        private int priority = 0;
        /// Receives a provisional press before arbitration.
        private @Nullable Consumer<SerialTapEvent> onSerialTapDown;
        /// Receives the winning release.
        private @Nullable Consumer<SerialTapEvent> onSerialTap;
        /// Disarms a previously reported press that did not become a tap.
        private @Nullable Consumer<SerialTapEvent> onSerialTapCancel;

        /// Creates a builder with default thresholds.
        private Builder() {}

        /// Mouse and pen movement tolerance in logical units.
        public Builder mouseSlopDp(float value) {
            mouseSlopDp = GestureContacts.checkSlop(value);
            return this;
        }

        /// Touch movement tolerance in logical units.
        public Builder touchSlopDp(float value) {
            touchSlopDp = GestureContacts.checkSlop(value);
            return this;
        }

        /// Maximum distance between mouse or pen taps.
        public Builder multiTapMouseSlopDp(float value) {
            multiTapMouseSlopDp = GestureContacts.checkSlop(value);
            return this;
        }

        /// Maximum distance between touch taps.
        public Builder multiTapTouchSlopDp(float value) {
            multiTapTouchSlopDp = GestureContacts.checkSlop(value);
            return this;
        }

        /// Maximum gap between release and the next press.
        public Builder timeout(Duration value) {
            if (!value.isPositive()) throw new IllegalArgumentException("Nonpositive tap timeout");
            timeout = value;
            return this;
        }

        /// Number of taps that completes a series immediately.
        public Builder maxTaps(int value) {
            if (value < 2) throw new IllegalArgumentException("Expected at least two taps");
            maxTaps = value;
            return this;
        }

        /// Whether only the final count is reported.
        public Builder exclusive(boolean value) {
            exclusive = value;
            return this;
        }

        /// Receives a committed count of two.
        public Builder onDoubleTap(@Nullable Consumer<SerialTapEvent> value) {
            onDoubleTap = value;
            return this;
        }

        /// Largest accepted pointer button.
        public Builder maxButton(int value) {
            if (value < 0) throw new IllegalArgumentException("Negative button");
            maxButton = value;
            return this;
        }

        /// Arena tie-breaking priority.
        public Builder priority(int value) {
            priority = value;
            return this;
        }

        /// Receives a provisional press before arbitration.
        public Builder onSerialTapDown(@Nullable Consumer<SerialTapEvent> value) {
            onSerialTapDown = value;
            return this;
        }

        /// Receives the winning release.
        public Builder onSerialTap(@Nullable Consumer<SerialTapEvent> value) {
            onSerialTap = value;
            return this;
        }

        /// Disarms a previously reported press that did not become a tap.
        public Builder onSerialTapCancel(@Nullable Consumer<SerialTapEvent> value) {
            onSerialTapCancel = value;
            return this;
        }

        /// Creates an independent recognizer with these settings.
        public SerialTapGestureRecognizer build() { return new SerialTapGestureRecognizer(this); }
    }

    /// Mouse and pen movement tolerance in logical units (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
    private final float mouseSlopDp;
    /// Touch movement tolerance in logical units (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
    private final float touchSlopDp;
    /// Maximum distance between mouse or pen taps (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
    private final float multiTapMouseSlopDp;
    /// Maximum distance between touch taps (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
    private final float multiTapTouchSlopDp;
    /// Maximum gap between release and the next press (`null` inherits {@link Environment#INTERACTION_HINTS}).
    private final @Nullable Duration timeout;
    /// Number of taps that completes a series immediately.
    private final int maxTaps;
    /// Whether only the final count is reported.
    private final boolean exclusive;
    /// Receives a committed count of two.
    private final @Nullable Consumer<SerialTapEvent> onDoubleTap;
    /// Largest accepted pointer button.
    private final int maxButton;
    /// Arena tie-breaking priority.
    private final int priority;
    /// Receives a provisional press before arbitration.
    private final @Nullable Consumer<SerialTapEvent> onSerialTapDown;
    /// Receives the winning release.
    private final @Nullable Consumer<SerialTapEvent> onSerialTap;
    /// Disarms a previously reported press that did not become a tap.
    private final @Nullable Consumer<SerialTapEvent> onSerialTapCancel;
    /// Independent live pointer sequences.
    private final GestureContacts<Contact> contacts = new GestureContacts<>();

    /// Last winning release, retained only while another tap may continue the series.
    private @Nullable SerialTapEvent previous;
    /// Mount owning the previous release.
    private @Nullable MountId mount;
    /// Surface on which the series began.
    private long surface;
    /// Deferred exclusive commitment.
    private @Nullable DeadlineHandle timer;

    /// Freezes the chosen options.
    private SerialTapGestureRecognizer(Builder builder) {
        mouseSlopDp = builder.mouseSlopDp;
        touchSlopDp = builder.touchSlopDp;
        multiTapMouseSlopDp = builder.multiTapMouseSlopDp;
        multiTapTouchSlopDp = builder.multiTapTouchSlopDp;
        timeout = builder.timeout;
        maxTaps = builder.maxTaps;
        exclusive = builder.exclusive;
        onDoubleTap = builder.onDoubleTap;
        maxButton = builder.maxButton;
        priority = builder.priority;
        onSerialTapDown = builder.onSerialTapDown;
        onSerialTap = builder.onSerialTap;
        onSerialTapCancel = builder.onSerialTapCancel;
    }

    /// Arena tie-breaking priority.
    @Override public int priority() { return priority; }

    /// Filters presses before allocating per-pointer state.
    @Override public boolean acceptsPointerDown(PointerEvent down, Widget owner, @Nullable PartId partId) {
        if (down.button() <= maxButton) return true;
        flush();
        return false;
    }

    /// One press competing for the next count.
    @NotNullByDefault
    private static final class Contact extends GestureContacts.Contact {
        /// Provisional count, confirmed only on a winning release.
        final int count;
        /// Time of the first press.
        final long first;
        /// Whether the release has been recorded.
        boolean fired;

        /// Extends the preceding series or begins an independent one.
        Contact(GestureArenaEntry entry, PointerEvent down, float slop, @Nullable SerialTapEvent prior) {
            super(entry, down, slop);
            count = prior == null ? 1 : prior.count() + 1;
            first = prior == null ? down.timestampNanos() : prior.firstTimestampNanos();
        }

        /// Includes the original button even on motion or cancellation.
        SerialTapEvent event() {
            return new SerialTapEvent(entry.owner(), entry.partId(), entry.pointerId(), down.kind(),
                    last.x(), last.y(), down.button(), count, last.modifiersMask(), first, last.timestampNanos());
        }
    }

    /// Tests the original lifetime and current input eligibility before delayed delivery.
    private boolean valid(SerialTapEvent event) {
        Widget owner = event.owner();
        if (!owner.isMounted() || !owner.mountId().equals(mount)) return false;
        var runtime = owner.runtime();
        @Nullable var frame = runtime.lastHitTestSnapshot();
        return !runtime.isClosed() && runtime.surfaceGeneration() == surface
                && frame != null && !frame.isBlocked(owner, event.partId(), runtime.visualPose());
    }

    /// Resolves the active multi-tap timeout from explicit builder config or the owner's environment hints.
    private Duration resolveTimeout(Widget owner, @Nullable InteractionHints hints) {
        if (timeout != null) return timeout;
        return (hints != null ? hints : owner.environment().get(Environment.INTERACTION_HINTS)).doubleClickInterval();
    }

    /// A later touch may have a different pointer id.
    private boolean matches(SerialTapEvent prior, GestureArenaEntry entry, PointerEvent down,
                            @Nullable InteractionHints hints) {
        boolean touch = down.kind() == PointerKind.TOUCH;
        float configuredTolerance = touch ? multiTapTouchSlopDp : multiTapMouseSlopDp;
        float tolerance = Float.isNaN(configuredTolerance)
                ? (touch
                        ? (hints != null ? hints : entry.owner().environment().get(Environment.INTERACTION_HINTS)).touchDoubleClickDistanceDp()
                        : (hints != null ? hints : entry.owner().environment().get(Environment.INTERACTION_HINTS)).mouseDoubleClickDistanceDp())
                : configuredTolerance;
        Duration effectiveTimeout = resolveTimeout(entry.owner(), hints);
        return prior.owner() == entry.owner() && prior.partId() == entry.partId()
                && prior.kind() == down.kind() && prior.button() == down.button()
                && down.timestampNanos() >= prior.timestampNanos()
                && down.timestampNanos() <= DeadlineScheduler.deadlineAfter(prior.timestampNanos(), effectiveTimeout)
                && Math.hypot(down.x() - prior.x(), down.y() - prior.y()) <= tolerance;
    }

    /// Takes over the previous deadline before any press callback.
    @Override public void onArenaEnter(GestureArenaEntry entry, PointerEvent down) {
        boolean touch = down.kind() == PointerKind.TOUCH;
        float configuredSlop = touch ? touchSlopDp : mouseSlopDp;
        @Nullable var prior = previous;
        boolean priorValid = prior != null && valid(prior);
        boolean needsHints = Float.isNaN(configuredSlop)
                || (priorValid && (timeout == null || Float.isNaN(touch ? multiTapTouchSlopDp : multiTapMouseSlopDp)));
        @Nullable InteractionHints hints = needsHints
                ? entry.owner().environment().get(Environment.INTERACTION_HINTS) : null;
        float slop = Float.isNaN(configuredSlop)
                ? (touch ? Objects.requireNonNull(hints).touchDragDistanceDp()
                        : Objects.requireNonNull(hints).mouseDragDistanceDp())
                : configuredSlop;
        boolean continues = priorValid && matches(Objects.requireNonNull(prior), entry, down, hints);
        var c = new Contact(entry, down, slop, continues ? prior : null);
        contacts.add(c);
        if (continues) cancelPending();
        else flush();
        if (onSerialTapDown != null && c.live()) onSerialTapDown.accept(c.event());
    }

    /// Leaves valid releases pending until the arena sweeps or a hold is released.
    @Override public void onPointerEvent(GestureArenaEntry entry, PointerEvent event) {
        var c = contacts.get(entry);
        c.last = event;
        if (event.action() == PointerAction.CANCEL || c.outsideSlop()) {
            entry.resolve(GestureDisposition.REJECTED);
        } else if (event.action() == PointerAction.UP) {
            if (!c.live() || !c.hit()) entry.resolve(GestureDisposition.REJECTED);
            else if (entry.state() == GestureArenaState.ACTIVE) fire(c);
        }
    }

    /// A held tap may win after the physical release.
    @Override public void onAccepted(GestureArenaEntry entry) {
        var c = contacts.get(entry);
        if (c.last.action() == PointerAction.UP) fire(c);
    }

    /// Records a winning release independently of its now finished arena.
    private void fire(Contact c) {
        if (c.fired || !c.live()) return;
        c.fired = true;
        flush();
        if (!c.live()) return;
        var event = c.event();
        if (event.count() < maxTaps) {
            previous = event;
            mount = c.entry.mountId();
            surface = c.entry.surfaceGeneration();
            var owner = event.owner();
            var runtime = owner.runtime();
            runtime.inputDispatcher().gestureArena().watchSeries(this);
            if (exclusive) {
                long due = DeadlineScheduler.deadlineAfter(event.timestampNanos(), resolveTimeout(owner, null));
                timer = runtime.deadlines().scheduleAt(owner.mountScope(), due, this::flush);
            }
        }
        if (!exclusive || event.count() == maxTaps) commit(event);
    }

    /// Reports only committed counts.
    private void commit(SerialTapEvent event) {
        if (onSerialTap != null) onSerialTap.accept(event);
        if (event.count() == 2 && onDoubleTap != null) onDoubleTap.accept(event);
    }

    /// Ends the gap before invoking any user callback.
    private void flush() {
        @Nullable var event = previous;
        if (event == null) return;
        boolean deliver = exclusive && valid(event);
        cancelPending();
        if (deliver) commit(event);
    }

    /// Whether this gap still belongs to an eligible mount.
    boolean pendingValid() {
        return previous != null && valid(previous);
    }

    /// Discards a series on teardown or transfers its count to the new contact.
    void cancelPending() {
        if (previous == null) return;
        if (timer != null) timer.cancel();
        timer = null;
        previous.owner().runtime().inputDispatcher().gestureArena().forgetSeries(this);
        previous = null;
        mount = null;
    }

    /// Drops a gap before the owner loses its runtime.
    void onUnmount(Widget owner) {
        if (previous != null && previous.owner() == owner) cancelPending();
    }

    /// Disarms an unsuccessful press.
    @Override public void onRejected(GestureArenaEntry entry) { finish(entry); }

    /// Releases the completed contact.
    @Override public void onEnded(GestureArenaEntry entry) { finish(entry); }

    /// Cancels an interrupted series exactly once.
    private void finish(GestureArenaEntry entry) {
        var c = contacts.remove(entry);
        if (!c.fired && onSerialTapCancel != null && c.sameMount()) onSerialTapCancel.accept(c.event());
    }
}
