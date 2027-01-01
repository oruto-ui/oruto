package org.glavo.oruto.core.input;

import java.util.Objects;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One visited widget step recorded during capturing, at-target, bubbling, or post-route observation.
@NotNullByDefault
public record EventRouteHop(
        /// Mounted generation identity of the visited widget.
        MountId widgetId,
        /// Simple class name of the visited widget.
        String widgetType,
        /// Accessible semantic name of the widget, if set.
        @Nullable String semanticName,
        /// Targeted control subpart identity, if applicable.
        @Nullable PartId part,
        /// Routing phase active during this visit.
        EventPhase phase,
        /// Whether this widget had a listener or control handler invoked during this hop.
        boolean listenerInvoked,
        /// Whether propagation flipped from unstopped to stopped during this hop.
        boolean stoppedHere,
        /// Whether default prevention flipped from false to true during this hop.
        boolean preventedHere,
        /// Whether this hop executed in read-only post-route observation mode.
        boolean observing) {
    /// Rejects missing identity, type, or phase metadata.
    public EventRouteHop {
        Objects.requireNonNull(widgetId, "widgetId");
        Objects.requireNonNull(widgetType, "widgetType");
        Objects.requireNonNull(phase, "phase");
    }
}
