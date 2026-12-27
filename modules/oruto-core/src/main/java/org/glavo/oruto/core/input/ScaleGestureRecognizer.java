package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.function.Predicate;

/// Combines contacts on one mounted owner into pan, pinch and clockwise rotation.
/// Changing the contact set preserves accumulated transforms and starts a new velocity window.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ScaleGestureRecognizer implements GestureRecognizer {
    /// Creates a configuration for a two-contact gesture.
    public static Builder builder() { return new Builder(); }

    /// Mutable settings copied by each build.
    @NotNullByDefault
    public static final class Builder {
        /// Minimum contacts required to start the gesture.
        private int minPointers = 2;
        /// Touch focal displacement threshold in logical units.
        private float touchSlopDp = 8f;
        /// Mouse and pen focal displacement threshold in logical units.
        private float mouseSlopDp = 5f;
        /// Span change required to start a pinch.
        private float spanSlopDp = 12f;
        /// Twist angle required to start rotation.
        private float rotationSlopRadians = 0.08f;
        /// Whether a remaining contact can continue panning below the initial quorum.
        private boolean continueOnSinglePointer = true;
        /// Tie-breaking priority within each pointer arena.
        private int priority = 0;
        /// Optional device and button filter.
        private @Nullable Predicate<PointerEvent> pointerFilter;
        /// Optional eligibility check before claiming any contacts.
        private @Nullable Predicate<ScaleStartEvent> canStart;
        /// Receives the initial centroid once ownership is secured.
        private @Nullable Consumer<ScaleStartEvent> onStart;
        /// Receives each motion including the threshold-crossing sample.
        private @Nullable Consumer<ScaleUpdateEvent> onUpdate;
        /// Receives the final release or cancellation once per gesture.
        private @Nullable Consumer<ScaleEndEvent> onEnd;

        /// Uses the standard touch and pointer thresholds.
        private Builder() {}

        /// Minimum contacts required to start the gesture.
        public Builder minPointers(int value) {
            if (value < 1) throw new IllegalArgumentException("Expected at least one pointer");
            minPointers = value;
            return this;
        }

        /// Touch focal displacement threshold in logical units.
        public Builder touchSlopDp(float value) {
            touchSlopDp = GestureContacts.checkSlop(value);
            return this;
        }

        /// Mouse and pen focal displacement threshold in logical units.
        public Builder mouseSlopDp(float value) {
            mouseSlopDp = GestureContacts.checkSlop(value);
            return this;
        }

        /// Span change required to start a pinch.
        public Builder spanSlopDp(float value) {
            spanSlopDp = GestureContacts.checkSlop(value);
            return this;
        }

        /// Twist angle required to start rotation.
        public Builder rotationSlopRadians(float value) {
            rotationSlopRadians = GestureContacts.checkSlop(value);
            return this;
        }

        /// Whether a remaining contact can continue panning below the initial quorum.
        public Builder continueOnSinglePointer(boolean value) {
            continueOnSinglePointer = value;
            return this;
        }

        /// Tie-breaking priority within each pointer arena.
        public Builder priority(int value) {
            priority = value;
            return this;
        }

        /// Optional device and button filter.
        public Builder pointerFilter(@Nullable Predicate<PointerEvent> value) {
            pointerFilter = value;
            return this;
        }

        /// Optional eligibility check before claiming any contacts.
        public Builder canStart(@Nullable Predicate<ScaleStartEvent> value) {
            canStart = value;
            return this;
        }

        /// Receives the initial centroid once ownership is secured.
        public Builder onStart(@Nullable Consumer<ScaleStartEvent> value) {
            onStart = value;
            return this;
        }

        /// Receives each motion including the threshold-crossing sample.
        public Builder onUpdate(@Nullable Consumer<ScaleUpdateEvent> value) {
            onUpdate = value;
            return this;
        }

        /// Receives the final release or cancellation once per gesture.
        public Builder onEnd(@Nullable Consumer<ScaleEndEvent> value) {
            onEnd = value;
            return this;
        }

        /// Builds a recognizer with independent contact state.
        public ScaleGestureRecognizer build() { return new ScaleGestureRecognizer(this); }
    }

    /// Minimum contacts required to start the gesture.
    private final int minPointers;
    /// Touch focal displacement threshold in logical units.
    private final float touchSlopDp;
    /// Mouse and pen focal displacement threshold in logical units.
    private final float mouseSlopDp;
    /// Span change required to start a pinch.
    private final float spanSlopDp;
    /// Twist angle required to start rotation.
    private final float rotationSlopRadians;
    /// Whether a remaining contact can continue panning below the initial quorum.
    private final boolean continueOnSinglePointer;
    /// Tie-breaking priority within each pointer arena.
    private final int priority;
    /// Optional device and button filter.
    private final @Nullable Predicate<PointerEvent> pointerFilter;
    /// Optional eligibility check before claiming any contacts.
    private final @Nullable Predicate<ScaleStartEvent> canStart;
    /// Receives the initial centroid once ownership is secured.
    private final @Nullable Consumer<ScaleStartEvent> onStart;
    /// Receives each motion including the threshold-crossing sample.
    private final @Nullable Consumer<ScaleUpdateEvent> onUpdate;
    /// Receives the final release or cancellation once per gesture.
    private final @Nullable Consumer<ScaleEndEvent> onEnd;
    /// Simultaneously mounted registrations sharing this recognizer.
    private final ArrayList<Session> sessions = new ArrayList<>();

    /// Freezes the options for future sessions.
    private ScaleGestureRecognizer(Builder builder) {
        minPointers = builder.minPointers;
        touchSlopDp = builder.touchSlopDp;
        mouseSlopDp = builder.mouseSlopDp;
        spanSlopDp = builder.spanSlopDp;
        rotationSlopRadians = builder.rotationSlopRadians;
        continueOnSinglePointer = builder.continueOnSinglePointer;
        priority = builder.priority;
        pointerFilter = builder.pointerFilter;
        canStart = builder.canStart;
        onStart = builder.onStart;
        onUpdate = builder.onUpdate;
        onEnd = builder.onEnd;
    }

    /// Priority shared by all contacts in the group.
    @Override public int priority() { return priority; }

    /// Applies the same filter to new and cooperating contacts.
    @Override public boolean acceptsPointerDown(PointerEvent down, Widget owner, @Nullable PartId partId) {
        return pointerFilter == null || pointerFilter.test(down);
    }

    /// Looks up the registration lifetime without boxing device ids.
    private @Nullable Session find(GestureArenaEntry entry) {
        for (int i = 0; i < sessions.size(); i++) {
            var session = sessions.get(i);
            if (session.owner == entry.owner() && session.mount.equals(entry.mountId())) return session;
        }
        return null;
    }

    /// Existing gestures absorb a new contact only after its DOWN route permits it.
    @Override public void onArenaEnter(GestureArenaEntry entry, PointerEvent down) {
        @Nullable var session = find(entry);
        if (session == null) {
            session = new Session(entry, down);
            sessions.add(session);
        }
        session.contacts.add(new Contact(entry, down));
        if (session.started) entry.resolve(GestureDisposition.ACCEPTED);
        else session.reanchor(down);
    }

    /// A cooperative winner can supply the missing first finger after enrollment closes.
    void tryUpgrade(GestureArenaEntry arriving, GestureArenaManager manager) {
        @Nullable var session = find(arriving);
        if (minPointers != 2 || session == null || session.started || session.contacts.size() != 1) return;
        @Nullable var prior = manager.upgradeCandidate(arriving);
        if (prior == null) return;
        var down = session.contacts.getFirst().last;
        var start = new ScaleStartEvent(session.owner, session.part, (prior.x() + down.x()) * 0.5f,
                (prior.y() + down.y()) * 0.5f, 2, down.modifiersMask(), down.timestampNanos());
        if (canStart != null && !canStart.test(start)) {
            arriving.resolve(GestureDisposition.REJECTED);
            return;
        }
        @Nullable var upgraded = manager.tryUpgradeActivePointer(arriving, prior.pointerId());
        if (upgraded == null) return;
        session.contacts.addFirst(new Contact(upgraded, prior));
        session.reanchor(down);
        session.start(start, true);
    }

    /// Routes each sample to its original contact even when a pointer id is reused.
    @Override public void onPointerEvent(GestureArenaEntry entry, PointerEvent event) {
        @Nullable var session = find(entry);
        if (session == null) return;
        @Nullable var contact = session.contact(entry);
        if (contact == null) return;
        contact.last = event;
        session.last = event;
        switch (event.action()) {
            case MOVE -> session.move(event);
            case UP -> {
                if (session.started) session.lift(contact);
                else entry.resolve(GestureDisposition.REJECTED);
            }
            case CANCEL -> {
                if (session.started) session.finish(true);
                else entry.resolve(GestureDisposition.REJECTED);
            }
            default -> {}
        }
    }

    /// The original group starts together. Later arrivals only change the anchor.
    @Override public void onAccepted(GestureArenaEntry entry) {
        @Nullable var session = find(entry);
        if (session != null && session.started) {
            @Nullable var contact = session.contact(entry);
            if (contact != null) session.reanchor(contact.last);
        }
    }

    /// Removes a lost candidate without interrupting an already established group.
    @Override public void onRejected(GestureArenaEntry entry) {
        @Nullable var session = find(entry);
        if (session == null) return;
        @Nullable var contact = session.contact(entry);
        if (contact == null) return;
        session.contacts.remove(contact);
        if (session.contacts.isEmpty()) sessions.remove(session);
        else if (!session.started) session.reanchor(session.last);
    }

    /// An unexpected end of any participating pointer cancels the entire gesture.
    @Override public void onEnded(GestureArenaEntry entry) {
        @Nullable var session = find(entry);
        if (session == null || session.contact(entry) == null) return;
        if (session.started) session.finish(true);
        else onRejected(entry);
    }

    /// One enrollment and its latest coordinates.
    @NotNullByDefault
    private static final class Contact {
        /// Unique participation in this pointer sequence.
        final GestureArenaEntry entry;
        /// Latest immutable sample.
        PointerEvent last;

        /// Anchors a new contact at its current location.
        Contact(GestureArenaEntry entry, PointerEvent sample) {
            this.entry = entry;
            last = sample;
        }
    }

    /// Geometry and velocity history shared by the current set of contacts.
    @NotNullByDefault
    private final class Session {
        /// Widget that enrolled the gesture.
        final Widget owner;
        /// Original mount generation.
        final MountId mount;
        /// Hit part of the first contact.
        final @Nullable PartId part;
        /// Stable ordering defines the rotation axis.
        final ArrayList<Contact> contacts = new ArrayList<>();
        /// Last sample for release and lifecycle callbacks.
        PointerEvent last;
        /// True only after the entire group wins.
        boolean started;
        /// Current centroid and spans in surface coordinates.
        double x, y, span, spanX, spanY;
        /// Segment reference spans and previous direction.
        double initialSpan, initialX, initialY, angle;
        /// Last emitted centroid, magnification and unwrapped rotation.
        double prevX, prevY, prevScale = 1, prevRotation;
        /// Cumulative magnification at the last contact change.
        double base = 1, baseX = 1, baseY = 1;
        /// Uniform and independent axis factors and unwrapped clockwise angle.
        double scale = 1, scaleX = 1, scaleY = 1, rotation;
        /// Focal coordinates and cumulative scale sampled without per-move objects.
        final double[] xs = new double[4], ys = new double[4], scales = new double[4];
        /// Monotonic sample times.
        final long[] times = new long[4];
        /// Next write slot and number of valid samples.
        int head, count;

        /// Binds the original target for all notifications.
        Session(GestureArenaEntry entry, PointerEvent down) {
            owner = entry.owner();
            mount = entry.mountId();
            part = entry.partId();
            last = down;
        }

        /// Finds the exact enrollment, never just a reused pointer id.
        @Nullable Contact contact(GestureArenaEntry entry) {
            for (int i = 0; i < contacts.size(); i++) {
                var c = contacts.get(i);
                if (c.entry == entry) return c;
            }
            return null;
        }

        /// Measures twice the mean distance from the centroid and returns the first pair's angle.
        double measure() {
            int n = contacts.size();
            x = y = span = spanX = spanY = 0;
            for (int i = 0; i < n; i++) {
                var p = contacts.get(i).last;
                x += p.x();
                y += p.y();
            }
            x /= n;
            y /= n;
            if (n == 1) return 0;
            for (int i = 0; i < n; i++) {
                var p = contacts.get(i).last;
                double dx = p.x() - x, dy = p.y() - y;
                span += Math.hypot(dx, dy);
                spanX += Math.abs(dx);
                spanY += Math.abs(dy);
            }
            span *= 2.0 / n;
            spanX *= 2.0 / n;
            spanY *= 2.0 / n;
            var a = contacts.getFirst().last;
            var b = contacts.get(1).last;
            return Math.atan2((double) b.y() - a.y(), (double) b.x() - a.x());
        }

        /// Preserves cumulative motion while resetting deltas and velocity at a membership change.
        void reanchor(PointerEvent event) {
            last = event;
            angle = measure();
            initialSpan = span;
            initialX = spanX;
            initialY = spanY;
            if (!started) rotation = 0;
            prevX = x;
            prevY = y;
            prevRotation = rotation;
            base = prevScale = scale;
            baseX = scaleX;
            baseY = scaleY;
            head = count = 0;
            sample();
        }

        /// Claims every contact before publishing the first callback.
        void start(ScaleStartEvent event, boolean upgraded) {
            // A start predicate may retire any of the contacts it is examining.
            var claims = new ArrayList<GestureArenaEntry>(contacts.size());
            for (var contact : contacts) claims.add(contact.entry);
            if (!upgraded && canStart != null && !canStart.test(event)) {
                for (var entry : claims) entry.resolve(GestureDisposition.REJECTED);
                return;
            }
            if (!owner.isMounted() || !owner.runtime().inputDispatcher().gestureArena().tryClaimAll(claims)) return;
            started = true;
            if (onStart != null) onStart.accept(event);
            if (started) update();
        }

        /// Accumulates the shortest turn across the negative/positive pi seam.
        void move(PointerEvent event) {
            if (!started && contacts.size() < minPointers) return;
            double next = measure();
            double turn = next - angle;
            if (turn > Math.PI) turn -= 2 * Math.PI;
            if (turn <= -Math.PI) turn += 2 * Math.PI;
            angle = next;
            rotation += turn;
            if (!started) {
                float slop = event.kind() == PointerKind.TOUCH ? touchSlopDp : mouseSlopDp;
                if (Math.hypot(x - prevX, y - prevY) <= slop && Math.abs(span - initialSpan) <= spanSlopDp
                        && Math.abs(rotation) <= rotationSlopRadians) return;
                var start = new ScaleStartEvent(owner, part, (float) x, (float) y, contacts.size(),
                        event.modifiersMask(), event.timestampNanos());
                start(start, false);
            } else update();
        }

        /// Reports movement from the last emitted sample, including the initial threshold crossing.
        void update() {
            scale = initialSpan < 1 ? base : base * Math.max(0.0001, span / initialSpan);
            scaleX = initialX < 1 ? baseX : baseX * spanX / initialX;
            scaleY = initialY < 1 ? baseY : baseY * spanY / initialY;
            sample();
            if (onUpdate != null) {
                var update = new ScaleUpdateEvent(owner, part, (float) x, (float) y,
                        (float) (x - prevX), (float) (y - prevY), (float) scale, (float) scaleX, (float) scaleY,
                        (float) (scale / prevScale), (float) rotation, (float) (rotation - prevRotation),
                        contacts.size(), last.modifiersMask(), last.timestampNanos());
                prevX = x;
                prevY = y;
                prevScale = scale;
                prevRotation = rotation;
                onUpdate.accept(update);
            }
        }

        /// Keeps distinct timestamps in a four-sample window.
        void sample() {
            long time = last.timestampNanos();
            if (count > 0 && times[(head + 3) & 3] == time) {
                head = (head + 3) & 3;
                count--;
            }
            xs[head] = x;
            ys[head] = y;
            scales[head] = scale;
            times[head] = time;
            head = (head + 1) & 3;
            count = Math.min(4, count + 1);
        }

        /// Returns change per second over the last 100 ms of this segment.
        float velocity(double[] values) {
            int newest = (head + 3) & 3;
            for (int i = count; i > 1; i--) {
                int oldest = (head + 4 - i) & 3;
                long dt = times[newest] - times[oldest];
                if (dt > 0 && last.timestampNanos() - times[oldest] <= 100_000_000L) {
                    return (float) ((values[newest] - values[oldest]) * 1e9 / dt);
                }
            }
            return 0;
        }

        /// A lift either starts a fresh geometry segment or finishes normally.
        void lift(Contact contact) {
            contacts.remove(contact);
            if (contacts.isEmpty() || !continueOnSinglePointer && contacts.size() < minPointers) finish(false);
            else reanchor(last);
        }

        /// Detaches first so sibling arena termination cannot recurse or duplicate the end event.
        void finish(boolean cancelled) {
            sessions.remove(this);
            started = false;
            var manager = owner.runtime().inputDispatcher().gestureArena();
            for (int i = 0; i < contacts.size(); i++) {
                var entry = contacts.get(i).entry;
                if (entry.isActive()) manager.cancelPointer(entry.pointerId());
            }
            if (onEnd != null) {
                onEnd.accept(new ScaleEndEvent(owner, part, cancelled ? 0 : velocity(xs),
                        cancelled ? 0 : velocity(ys), cancelled ? 0 : velocity(scales),
                        cancelled ? 0 : contacts.size(), cancelled, last.modifiersMask(), last.timestampNanos()));
            }
        }
    }
}
