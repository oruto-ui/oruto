package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Arbitrates pointer streams on the UI thread. A shared instance can have multiple
/// simultaneous entries, so keep per-contact state keyed by the entry.
@SuppressWarnings("exports")
@NotNullByDefault
public interface GestureRecognizer {
    /// Higher priorities win ties. Equal priorities follow target-first enrollment order.
    default int priority() { return 0; }

    /// Allows an active single-pointer gesture to yield to a combined gesture on
    /// the same widget or an ancestor. The previous entry ends before handoff.
    default boolean allowsMultiPointerTakeover() { return false; }

    /// Filters presses before creating an entry.
    default boolean acceptsPointerDown(PointerEvent down, Widget owner, @Nullable PartId partId) { return true; }

    /// Opts into winning as the sole candidate before release if no cancelable press competes.
    default boolean acceptsSoleSurvivorOnClose() { return false; }

    /// Receives the initial press while enrollment is open.
    void onArenaEnter(GestureArenaEntry entry, PointerEvent down);

    /// Receives moves, release and cancellation while competing or owning the sequence.
    void onPointerEvent(GestureArenaEntry entry, PointerEvent event);

    /// Called once when this entry wins.
    void onAccepted(GestureArenaEntry entry);

    /// Called once on explicit withdrawal, loss or cancellation before winning.
    void onRejected(GestureArenaEntry entry);

    /// Called once when a winning entry finishes or is cancelled.
    default void onEnded(GestureArenaEntry entry) {}
}
