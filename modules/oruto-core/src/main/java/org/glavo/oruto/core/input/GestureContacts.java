package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;

/// Identity-indexed contacts for a recognizer shared by widgets or simultaneous pointers.
@NotNullByDefault
final class GestureContacts<C extends GestureContacts.Contact> {
    /// Per-entry input history shared by the built-in recognizers.
    @NotNullByDefault
    static class Contact {
        /// Unique arena participation.
        final GestureArenaEntry entry;
        /// Immutable press sample.
        final PointerEvent down;
        /// Movement tolerance in logical units.
        final float slop;
        /// Most recent sample including release or cancellation.
        PointerEvent last;

        /// Anchors the threshold to the original press.
        Contact(GestureArenaEntry entry, PointerEvent down, float slop) {
            this.entry = entry;
            this.down = last = down;
            this.slop = slop;
        }

        /// Whether a terminal callback still addresses the original widget lifetime.
        final boolean sameMount() {
            return entry.owner().isMounted() && entry.mountId().equals(entry.owner().mountId());
        }

        /// Whether a nonterminal callback can still be delivered.
        final boolean live() {
            return entry.isActive() && sameMount()
                    && entry.surfaceGeneration() == entry.owner().runtime().surfaceGeneration();
        }

        /// Distance from the press, independent of intermediate samples.
        final boolean outsideSlop() {
            return Math.hypot(last.x() - down.x(), last.y() - down.y()) > slop;
        }

        /// A release must still reach this widget through any translucent layers.
        final boolean hit() {
            var runtime = entry.owner().runtime();
            @Nullable var frame = runtime.lastHitTestSnapshot();
            if (frame == null) return false;
            int i = frame.entries().size();
            var pose = runtime.visualPose();
            while ((i = frame.hitIndex(last.x(), last.y(), last.kind(), i, pose)) >= 0) {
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

    /// Live participations, normally one or two.
    private final ArrayList<C> contacts = new ArrayList<>();

    /// Validates a logical threshold for a recognizer builder.
    static float checkSlop(float value) {
        if (!Float.isFinite(value) || value < 0f) throw new IllegalArgumentException("Invalid gesture slop");
        return value;
    }

    /// Registers a new contact before any callback can resolve it.
    void add(C contact) {
        contacts.add(contact);
    }

    /// Finds a participation without boxing the pointer identifier.
    C get(GestureArenaEntry entry) {
        for (int i = 0; i < contacts.size(); i++) {
            var contact = contacts.get(i);
            if (contact.entry == entry) return contact;
        }
        throw new IllegalStateException("Unknown gesture entry");
    }

    /// Releases the contact before invoking terminal listeners.
    C remove(GestureArenaEntry entry) {
        C contact = get(entry);
        contacts.remove(contact);
        return contact;
    }
}
