package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;

/// Recognizes a release within the press tolerance and the original hit route.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TapGestureRecognizer implements GestureRecognizer {
    /// Creates a tap recognizer with the default thresholds.
    public static TapGestureRecognizer onTap(Consumer<TapEvent> callback) {
        return builder().onTap(Objects.requireNonNull(callback)).build();
    }

    /// Configures callbacks and recognition thresholds.
    public static Builder builder() { return new Builder(); }

    /// Mutable configuration copied by each build.
    @NotNullByDefault
    public static final class Builder {
        /// Mouse and pen movement tolerance in logical units.
        private float mouseSlopDp = 5f;
        /// Touch movement tolerance in logical units.
        private float touchSlopDp = 8f;
        /// Largest accepted pointer button.
        private int maxButton = 1;
        /// Arena tie-breaking priority.
        private int priority = 0;
        /// Receives a provisional press before arbitration.
        private @Nullable Consumer<TapEvent> onTapDown;
        /// Receives the winning release.
        private @Nullable Consumer<TapEvent> onTap;
        /// Disarms a previously reported press that did not become a tap.
        private @Nullable Consumer<TapEvent> onTapCancel;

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

        /// Receives a provisional press before arbitration.
        public Builder onTapDown(@Nullable Consumer<TapEvent> value) {
            onTapDown = value;
            return this;
        }

        /// Receives the winning release.
        public Builder onTap(@Nullable Consumer<TapEvent> value) {
            onTap = value;
            return this;
        }

        /// Disarms a previously reported press that did not become a tap.
        public Builder onTapCancel(@Nullable Consumer<TapEvent> value) {
            onTapCancel = value;
            return this;
        }

        /// Creates an independent recognizer with these settings.
        public TapGestureRecognizer build() { return new TapGestureRecognizer(this); }
    }

    /// Mouse and pen movement tolerance in logical units.
    private final float mouseSlopDp;
    /// Touch movement tolerance in logical units.
    private final float touchSlopDp;
    /// Largest accepted pointer button.
    private final int maxButton;
    /// Arena tie-breaking priority.
    private final int priority;
    /// Receives a provisional press before arbitration.
    private final @Nullable Consumer<TapEvent> onTapDown;
    /// Receives the winning release.
    private final @Nullable Consumer<TapEvent> onTap;
    /// Disarms a previously reported press that did not become a tap.
    private final @Nullable Consumer<TapEvent> onTapCancel;
    /// Independent live pointer sequences.
    private final GestureContacts<Contact> contacts = new GestureContacts<>();

    /// Freezes the chosen options.
    private TapGestureRecognizer(Builder builder) {
        mouseSlopDp = builder.mouseSlopDp;
        touchSlopDp = builder.touchSlopDp;
        maxButton = builder.maxButton;
        priority = builder.priority;
        onTapDown = builder.onTapDown;
        onTap = builder.onTap;
        onTapCancel = builder.onTapCancel;
    }

    /// Arena tie-breaking priority.
    @Override public int priority() { return priority; }

    /// Filters presses before allocating per-pointer state.
    @Override public boolean acceptsPointerDown(PointerEvent down, Widget owner, @Nullable PartId partId) {
        return down.button() <= maxButton;
    }

    /// A provisional press and its eventual release.
    @NotNullByDefault
    private static final class Contact extends GestureContacts.Contact {
        /// A press listener needs a matching completion.
        boolean notified;
        /// The release has already been committed.
        boolean fired;

        /// Tracks the original press and hit part.
        Contact(GestureArenaEntry entry, PointerEvent down, float slop) { super(entry, down, slop); }

        /// Uses the original button even when the last sample is motion or cancellation.
        TapEvent event() {
            return new TapEvent(entry.owner(), entry.partId(), entry.pointerId(), down.kind(),
                    last.x(), last.y(), down.button(), last.modifiersMask(), last.timestampNanos());
        }

        /// A release must still reach this widget through any translucent layers.
        boolean hit() {
            @Nullable var frame = entry.owner().runtime().lastHitTestSnapshot();
            if (frame == null) return false;
            int i = frame.entries().size();
            while ((i = frame.hitIndex(last.x(), last.y(), last.kind(), i)) >= 0) {
                var hit = frame.entries().get(i);
                if (entry.partId() == null) {
                    for (@Nullable Widget w = hit.widget(); w != null; w = w.parent()) {
                        if (w == entry.owner()) return true;
                    }
                } else if (hit.widget() == entry.owner() && hit.partId() == entry.partId()) {
                    return true;
                }
                if (hit.policy() != HitTestPolicy.TRANSLUCENT) break;
            }
            return false;
        }
    }

    /// Reports the provisional press, if requested.
    @Override public void onArenaEnter(GestureArenaEntry entry, PointerEvent down) {
        var c = new Contact(entry, down, down.kind() == PointerKind.TOUCH ? touchSlopDp : mouseSlopDp);
        contacts.add(c);
        if (onTapDown != null && c.live()) {
            c.notified = true;
            onTapDown.accept(c.event());
        }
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

    /// Commits the tap before invoking the listener.
    private void fire(Contact c) {
        if (c.fired || !c.live()) return;
        c.fired = true;
        if (onTap != null) onTap.accept(c.event());
    }

    /// Disarms an unsuccessful press.
    @Override public void onRejected(GestureArenaEntry entry) { finish(entry); }

    /// Releases the completed contact.
    @Override public void onEnded(GestureArenaEntry entry) { finish(entry); }

    /// Pairs a reported press with at most one cancellation.
    private void finish(GestureArenaEntry entry) {
        var c = contacts.remove(entry);
        if (c.notified && !c.fired && onTapCancel != null && c.sameMount()) onTapCancel.accept(c.event());
    }
}
