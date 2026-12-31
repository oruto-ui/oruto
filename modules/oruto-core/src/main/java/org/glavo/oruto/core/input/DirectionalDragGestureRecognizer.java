package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.InteractionHints;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Predicate;

/// Locks a drag to the dominant displacement at threshold crossing, then reports both axes.
@NotNullByDefault
public final class DirectionalDragGestureRecognizer implements GestureRecognizer {
    /// Configures a horizontal drag.
    public static Builder horizontal() { return new Builder(DragDirection.HORIZONTAL); }

    /// Configures a vertical drag.
    public static Builder vertical() { return new Builder(DragDirection.VERTICAL); }

    /// Configures an unconstrained drag.
    public static Builder free() { return new Builder(DragDirection.FREE); }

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
        /// Axis required for acceptance.
        private final DragDirection direction;
        /// Optional filter for the initial press.
        private @Nullable Predicate<PointerEvent> pointerFilter;
        /// Vetoes a proposed start before the pointer is claimed.
        private @Nullable Predicate<DragStartEvent> canStart;
        /// Receives the entire initial displacement, including slop.
        private @Nullable Consumer<DragStartEvent> onStart;
        /// Receives each subsequent move.
        private @Nullable Consumer<DragUpdateEvent> onUpdate;
        /// Receives release velocity or cancellation.
        private @Nullable Consumer<DragEndEvent> onEnd;

        /// Creates a builder with default thresholds.
        private Builder(DragDirection direction) { this.direction = direction; }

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

        /// Optional filter for the initial press.
        public Builder pointerFilter(@Nullable Predicate<PointerEvent> value) {
            pointerFilter = value;
            return this;
        }

        /// Vetoes a proposed start before the pointer is claimed.
        public Builder canStart(@Nullable Predicate<DragStartEvent> value) {
            canStart = value;
            return this;
        }

        /// Receives the entire initial displacement, including slop.
        public Builder onStart(@Nullable Consumer<DragStartEvent> value) {
            onStart = value;
            return this;
        }

        /// Receives each subsequent move.
        public Builder onUpdate(@Nullable Consumer<DragUpdateEvent> value) {
            onUpdate = value;
            return this;
        }

        /// Receives release velocity or cancellation.
        public Builder onEnd(@Nullable Consumer<DragEndEvent> value) {
            onEnd = value;
            return this;
        }

        /// Creates an independent recognizer with these settings.
        public DirectionalDragGestureRecognizer build() { return new DirectionalDragGestureRecognizer(this); }
    }

    /// Mouse and pen movement tolerance in logical units (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
    private final float mouseSlopDp;
    /// Touch movement tolerance in logical units (`NaN` inherits {@link Environment#INTERACTION_HINTS}).
    private final float touchSlopDp;
    /// Largest accepted pointer button.
    private final int maxButton;
    /// Arena tie-breaking priority.
    private final int priority;
    /// Axis required for acceptance.
    private final DragDirection direction;
    /// Optional filter for the initial press.
    private final @Nullable Predicate<PointerEvent> pointerFilter;
    /// Vetoes a proposed start before the pointer is claimed.
    private final @Nullable Predicate<DragStartEvent> canStart;
    /// Receives the entire initial displacement, including slop.
    private final @Nullable Consumer<DragStartEvent> onStart;
    /// Receives each subsequent move.
    private final @Nullable Consumer<DragUpdateEvent> onUpdate;
    /// Receives release velocity or cancellation.
    private final @Nullable Consumer<DragEndEvent> onEnd;
    /// Independent live pointer sequences.
    private final GestureContacts<Contact> contacts = new GestureContacts<>();

    /// Freezes the chosen options.
    private DirectionalDragGestureRecognizer(Builder builder) {
        mouseSlopDp = builder.mouseSlopDp;
        touchSlopDp = builder.touchSlopDp;
        maxButton = builder.maxButton;
        priority = builder.priority;
        direction = builder.direction;
        pointerFilter = builder.pointerFilter;
        canStart = builder.canStart;
        onStart = builder.onStart;
        onUpdate = builder.onUpdate;
        onEnd = builder.onEnd;
    }

    /// Arena tie-breaking priority.
    @Override public int priority() { return priority; }

    /// Filters presses before allocating per-pointer state.
    @Override public boolean acceptsPointerDown(PointerEvent down, Widget owner, @Nullable PartId partId) {
        return down.button() <= maxButton && (pointerFilter == null || pointerFilter.test(down));
    }

    /// Recent motion of one contact. No sample objects are allocated for velocity estimation.
    @NotNullByDefault
    private static final class Contact extends GestureContacts.Contact {
        /// Maximum age of a velocity sample.
        private static final long WINDOW = 100_000_000L;
        /// Recent horizontal coordinates.
        final float[] sx = new float[4];
        /// Recent vertical coordinates.
        final float[] sy = new float[4];
        /// Corresponding monotonic timestamps.
        final long[] st = new long[4];
        /// Next write position in the ring.
        int head;
        /// Number of initialized positions.
        int count;
        /// Whether this drag won.
        boolean started;
        /// Whether its terminal callback was delivered.
        boolean ended;
        /// Shared proposal for the veto and start callbacks.
        private @Nullable DragStartEvent proposal;

        /// Records the origin as a potential velocity sample.
        Contact(GestureArenaEntry entry, PointerEvent down, float slop) {
            super(entry, down, slop);
            sample(down);
        }

        /// Includes the motion that crossed the threshold.
        DragStartEvent start() {
            if (proposal == null) {
                proposal = new DragStartEvent(entry.owner(), entry.partId(), entry.pointerId(), down.kind(),
                        down.x(), down.y(), last.x(), last.y(), last.x() - down.x(), last.y() - down.y(),
                        last.modifiersMask(), last.timestampNanos());
            }
            return proposal;
        }

        /// Appends a sample, replacing the oldest when full.
        void sample(PointerEvent event) {
            sx[head] = event.x();
            sy[head] = event.y();
            st[head] = event.timestampNanos();
            head = (head + 1) & 3;
            if (count < 4) count++;
        }

        /// Averages the longest recent interval with a positive elapsed time.
        float velocity(float[] positions) {
            int newest = (head + 3) & 3;
            for (int i = count; i > 1; i--) {
                int oldest = (head - i) & 3;
                long age = last.timestampNanos() - st[oldest];
                long elapsed = st[newest] - st[oldest];
                if (age >= 0 && age <= WINDOW && elapsed > 0) {
                    float speed = (positions[newest] - positions[oldest]) * 1_000_000_000f / elapsed;
                    return Math.clamp(speed, -8000f, 8000f);
                }
            }
            return 0f;
        }
    }

    /// Seeds velocity history with the original press.
    @Override public void onArenaEnter(GestureArenaEntry entry, PointerEvent down) {
        boolean touch = down.kind() == PointerKind.TOUCH;
        float configured = touch ? touchSlopDp : mouseSlopDp;
        float slop;
        if (Float.isNaN(configured)) {
            InteractionHints hints = entry.owner().environment().get(Environment.INTERACTION_HINTS);
            slop = touch ? hints.touchDragDistanceDp() : hints.mouseDragDistanceDp();
        } else {
            slop = configured;
        }
        contacts.add(new Contact(entry, down, slop));
    }

    /// Uses total motion to lock direction, then delivers incremental movement.
    @Override public void onPointerEvent(GestureArenaEntry entry, PointerEvent event) {
        var c = contacts.get(entry);
        var previous = c.last;
        c.last = event;
        if (event.action() != PointerAction.MOVE) {
            if (!c.started) {
                entry.resolve(GestureDisposition.REJECTED);
            } else if (event.action() == PointerAction.UP) {
                if (previous.x() != event.x() || previous.y() != event.y()) c.sample(event);
                end(c, false);
            } else {
                end(c, true);
            }
            return;
        }
        c.sample(event);
        float dx = event.x() - c.down.x();
        float dy = event.y() - c.down.y();
        if (c.started) {
            if (onUpdate != null && c.live()) {
                onUpdate.accept(new DragUpdateEvent(entry.owner(), entry.partId(), entry.pointerId(), event.kind(),
                        event.x(), event.y(), event.x() - previous.x(), event.y() - previous.y(),
                        dx, dy, event.modifiersMask(), event.timestampNanos()));
            }
            return;
        }

        float ax = Math.abs(dx);
        float ay = Math.abs(dy);
        if (direction == DragDirection.FREE) {
            if (Math.hypot(dx, dy) <= c.slop) return;
        } else {
            if (Math.max(ax, ay) <= c.slop) return;
            if (direction == DragDirection.HORIZONTAL ? ay > ax : ax > ay) {
                entry.resolve(GestureDisposition.REJECTED);
                return;
            }
        }
        if (!c.live() || canStart != null && !canStart.test(c.start())) {
            entry.resolve(GestureDisposition.REJECTED);
        } else {
            entry.resolve(GestureDisposition.ACCEPTED);
        }
    }

    /// The threshold-crossing sample belongs to the start callback alone.
    @Override public void onAccepted(GestureArenaEntry entry) {
        var c = contacts.get(entry);
        if (!c.live()) return;
        c.started = true;
        if (onStart != null) onStart.accept(c.start());
    }

    /// A losing candidate never sends drag callbacks.
    @Override public void onRejected(GestureArenaEntry entry) { contacts.remove(entry); }

    /// Lifecycle termination cancels an unfinished drag.
    @Override public void onEnded(GestureArenaEntry entry) { end(contacts.remove(entry), true); }

    /// Reports a single terminal sample, suppressing stale momentum after a pause.
    private void end(Contact c, boolean cancelled) {
        if (!c.started || c.ended) return;
        c.ended = true;
        if (onEnd == null || !c.sameMount()) return;
        var event = c.last;
        var entry = c.entry;
        float vx = cancelled ? 0 : c.velocity(c.sx);
        float vy = cancelled ? 0 : c.velocity(c.sy);
        onEnd.accept(new DragEndEvent(entry.owner(), entry.partId(), entry.pointerId(), event.kind(),
                event.x(), event.y(), vx, vy, cancelled, event.modifiersMask(), event.timestampNanos()));
    }
}
