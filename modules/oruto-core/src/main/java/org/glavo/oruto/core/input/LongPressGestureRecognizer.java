package org.glavo.oruto.core.input;

import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DeadlineScheduler;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.InteractionHints;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.function.Consumer;

/// Recognizes a stationary press on the unscaled monotonic clock and optionally tracks its drag.
@NotNullByDefault
public final class LongPressGestureRecognizer implements GestureRecognizer {
    /// Configures callbacks and recognition thresholds.
    public static Builder builder() { return new Builder(); }

    /// Mutable configuration copied by each build.
    @NotNullByDefault
    public static final class Builder {
        /// Mouse and pen movement tolerance in logical units (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
        private float mouseSlopDp = Float.NaN;
        /// Touch movement tolerance in logical units (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
        private float touchSlopDp = Float.NaN;
        /// Largest accepted pointer button.
        private int maxButton = 1;
        /// Arena tie-breaking priority.
        private int priority = 0;
        /// Positive delay from the press timestamp (`null` inherits {@link Environment#INTERACTION_HINTS}).
        private @Nullable Duration duration;
        /// Receives the accepted hold at the deadline.
        private @Nullable Consumer<LongPressEvent> onLongPressStart;
        /// Receives movement after acceptance.
        private @Nullable Consumer<LongPressEvent> onLongPressMoveUpdate;
        /// Receives a normal release after acceptance.
        private @Nullable Consumer<LongPressEvent> onLongPressEnd;
        /// Receives cancellation of an accepted hold.
        private @Nullable Consumer<LongPressEvent> onLongPressCancel;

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

        /// Positive delay from the press timestamp.
        public Builder duration(Duration value) {
            if (value.isZero() || value.isNegative()) throw new IllegalArgumentException("Expected positive duration");
            duration = value;
            return this;
        }

        /// Receives the accepted hold at the deadline.
        public Builder onLongPressStart(@Nullable Consumer<LongPressEvent> value) {
            onLongPressStart = value;
            return this;
        }

        /// Receives movement after acceptance.
        public Builder onLongPressMoveUpdate(@Nullable Consumer<LongPressEvent> value) {
            onLongPressMoveUpdate = value;
            return this;
        }

        /// Receives a normal release after acceptance.
        public Builder onLongPressEnd(@Nullable Consumer<LongPressEvent> value) {
            onLongPressEnd = value;
            return this;
        }

        /// Receives cancellation of an accepted hold.
        public Builder onLongPressCancel(@Nullable Consumer<LongPressEvent> value) {
            onLongPressCancel = value;
            return this;
        }

        /// Creates an independent recognizer with these settings.
        public LongPressGestureRecognizer build() { return new LongPressGestureRecognizer(this); }
    }

    /// Mouse and pen movement tolerance in logical units (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
    private final float mouseSlopDp;
    /// Touch movement tolerance in logical units (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
    private final float touchSlopDp;
    /// Largest accepted pointer button.
    private final int maxButton;
    /// Arena tie-breaking priority.
    private final int priority;
    /// Positive delay from the press timestamp (`null` inherits {@link Environment#INTERACTION_HINTS}).
    private final @Nullable Duration duration;
    /// Receives the accepted hold at the deadline.
    private final @Nullable Consumer<LongPressEvent> onLongPressStart;
    /// Receives movement after acceptance.
    private final @Nullable Consumer<LongPressEvent> onLongPressMoveUpdate;
    /// Receives a normal release after acceptance.
    private final @Nullable Consumer<LongPressEvent> onLongPressEnd;
    /// Receives cancellation of an accepted hold.
    private final @Nullable Consumer<LongPressEvent> onLongPressCancel;
    /// Independent live pointer sequences.
    private final GestureContacts<Contact> contacts = new GestureContacts<>();

    /// Freezes the chosen options.
    private LongPressGestureRecognizer(Builder builder) {
        mouseSlopDp = builder.mouseSlopDp;
        touchSlopDp = builder.touchSlopDp;
        maxButton = builder.maxButton;
        priority = builder.priority;
        duration = builder.duration;
        onLongPressStart = builder.onLongPressStart;
        onLongPressMoveUpdate = builder.onLongPressMoveUpdate;
        onLongPressEnd = builder.onLongPressEnd;
        onLongPressCancel = builder.onLongPressCancel;
    }

    /// Arena tie-breaking priority.
    @Override public int priority() { return priority; }

    /// Filters presses before allocating per-pointer state.
    @Override public boolean acceptsPointerDown(PointerEvent down, Widget owner, @Nullable PartId partId) {
        return down.button() <= maxButton;
    }

    /// One delay and its post-acceptance lifetime.
    @NotNullByDefault
    private static final class Contact extends GestureContacts.Contact {
        /// One-shot alarm until acceptance or rejection.
        @Nullable DeadlineHandle timer;
        /// Whether the deadline won arbitration.
        boolean started;
        /// Whether a normal release has been delivered.
        boolean completed;

        /// Records the press before scheduling the deadline.
        Contact(GestureArenaEntry entry, PointerEvent down, float slop) { super(entry, down, slop); }

        /// Disarms an outstanding alarm.
        void cancelTimer() {
            if (timer != null) timer.cancel();
            timer = null;
        }

        /// Reports both the original press and the current position.
        LongPressEvent event(long time) {
            return new LongPressEvent(entry.owner(), entry.partId(), entry.pointerId(), down.kind(),
                    down.x(), down.y(), last.x(), last.y(), last.modifiersMask(), time);
        }
    }

    /// Schedules one mount-scoped alarm relative to the input timestamp.
    @Override public void onArenaEnter(GestureArenaEntry entry, PointerEvent down) {
        boolean touch = down.kind() == PointerKind.TOUCH;
        float configuredSlop = touch ? touchSlopDp : mouseSlopDp;
        @Nullable InteractionHints hints = Float.isNaN(configuredSlop) || duration == null
                ? entry.owner().environment().get(Environment.INTERACTION_HINTS) : null;
        float slop = Float.isNaN(configuredSlop)
                ? (touch ? java.util.Objects.requireNonNull(hints).touchDragDistanceDp()
                        : java.util.Objects.requireNonNull(hints).mouseDragDistanceDp())
                : configuredSlop;
        Duration effectiveDuration = duration != null ? duration
                : java.util.Objects.requireNonNull(hints).longPressDuration();
        var c = new Contact(entry, down, slop);
        contacts.add(c);
        var owner = entry.owner();
        long due = DeadlineScheduler.deadlineAfter(down.timestampNanos(), effectiveDuration);
        c.timer = owner.runtime().deadlines().scheduleAt(owner.mountScope(), due, () -> {
            if (entry.state() != GestureArenaState.PENDING) return;
            // Resolution revalidates disabled ancestors and modal coverage.
            entry.resolve(c.live() ? GestureDisposition.ACCEPTED : GestureDisposition.REJECTED);
        });
    }

    /// Before acceptance, movement beyond slop or any release withdraws the hold.
    @Override public void onPointerEvent(GestureArenaEntry entry, PointerEvent event) {
        var c = contacts.get(entry);
        c.last = event;
        if (!c.started) {
            if (event.action() != PointerAction.MOVE || c.outsideSlop()) entry.resolve(GestureDisposition.REJECTED);
        } else if (event.action() == PointerAction.MOVE) {
            if (onLongPressMoveUpdate != null && c.live()) onLongPressMoveUpdate.accept(c.event(event.timestampNanos()));
        } else if (event.action() == PointerAction.UP) {
            c.completed = true;
            if (onLongPressEnd != null && c.live()) onLongPressEnd.accept(c.event(event.timestampNanos()));
        }
    }

    /// Starts post-hold tracking at the last observed coordinates.
    @Override public void onAccepted(GestureArenaEntry entry) {
        var c = contacts.get(entry);
        c.cancelTimer();
        if (!c.live()) return;
        c.started = true;
        if (onLongPressStart != null) {
            onLongPressStart.accept(c.event(entry.owner().runtime().deadlines().nowNanos()));
        }
    }

    /// Withdraws the pending alarm.
    @Override public void onRejected(GestureArenaEntry entry) { contacts.remove(entry).cancelTimer(); }

    /// An accepted hold ends with exactly one release or cancellation.
    @Override public void onEnded(GestureArenaEntry entry) {
        var c = contacts.remove(entry);
        c.cancelTimer();
        if (c.started && !c.completed && onLongPressCancel != null && c.sameMount()) {
            long time = c.last.action() == PointerAction.CANCEL ? c.last.timestampNanos()
                    : entry.owner().runtime().deadlines().nowNanos();
            onLongPressCancel.accept(c.event(time));
        }
    }
}
