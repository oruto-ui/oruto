package org.glavo.oruto.core.input;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.MountId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable diagnostic snapshot of one routed input event and its complete dispatch timeline.
@NotNullByDefault
public record EventRouteTrace(
        /// Monotonically increasing sequence number assigned while tracing is enabled.
        long sequence,
        /// Event timestamp in nanoseconds.
        long timestampNanos,
        /// Input category for filtering.
        EventRouteKind kind,
        /// Concise human-readable summary of the event and any pre-routing consumer.
        String eventSummary,
        /// Mounted identity of the routed target widget, or {@code null} for untargeted pre-routing consumption.
        @Nullable MountId targetId,
        /// Whether propagation was stopped, default was prevented, or a pre-routing filter consumed the event.
        boolean consumed,
        /// Whether {@link RoutedEventContext#preventDefault()} was triggered along this route.
        boolean defaultPrevented,
        /// Mounted identity of the widget that first stopped propagation or prevented default, if any.
        @Nullable MountId consumedByWidgetId,
        /// Routing phase in which {@link #consumedByWidgetId()} first consumed the event, if any.
        @Nullable EventPhase consumedPhase,
        /// Ordered sequence of visited hops across capturing, at-target, bubbling, and observation.
        @Unmodifiable List<EventRouteHop> hops) {
    /// Rejects null required fields and snapshots the hop list immutably.
    public EventRouteTrace {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(eventSummary, "eventSummary");
        hops = List.copyOf(hops);
    }
}
