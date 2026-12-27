package org.glavo.oruto.core.input;

import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// UI-thread handle for one recognizer, mount and pointer sequence.
/// Retained handles become inert when their sequence ends.
@SuppressWarnings("exports")
@NotNullByDefault
public interface GestureArenaEntry {
    /// Device pointer identifier, which the platform may reuse.
    int pointerId();

    /// Increasing sequence number shared by candidates for the same press.
    long gestureSequence();

    /// Widget that registered this recognizer.
    Widget owner();

    /// Owner's mount generation at enrollment.
    MountId mountId();

    /// Hit part on the owner, or null for a whole widget or ancestor.
    @Nullable PartId partId();

    /// Surface generation at enrollment.
    long surfaceGeneration();

    /// Current state of this participation, including individual rejection.
    GestureArenaState state();

    /// True for both live candidates and the winner.
    boolean isActive();

    /// Requests ownership or withdraws. Claims during enrollment wait for capture decisions.
    void resolve(GestureDisposition disposition);

    /// Defers automatic resolution across release. Repeated holds by this entry count once.
    void hold();

    /// Drops this entry's hold and completes a deferred sweep after the last hold.
    void release();
}
