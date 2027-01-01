package org.glavo.oruto.core.input;

import java.util.ArrayList;
import java.util.Locale;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Mutable per-route accumulator allocated only while an {@link EventTraceListener} is attached.
@NotNullByDefault
final class EventTraceRecorder {
    /// Sequence number of the active trace.
    private final long sequence;
    /// Timestamp of the routed event in nanoseconds.
    private final long timestampNanos;
    /// Event category.
    private final EventRouteKind kind;
    /// Summary label describing the event.
    private String eventSummary;
    /// Mounted identity of the resolved target, if any.
    private final @Nullable MountId targetId;
    /// Targeted control subpart, if any.
    private final @Nullable PartId targetPart;
    /// Ordered hops captured for this route.
    private final ArrayList<EventRouteHop> hops = new ArrayList<>(8);
    /// Whether any hop or pre-routing consumer handled this event.
    private boolean consumed;
    /// Whether default action was prevented.
    private boolean defaultPrevented;
    /// First widget identity that stopped propagation or prevented default.
    private @Nullable MountId consumedByWidgetId;
    /// Phase in which the first consumption occurred.
    private @Nullable EventPhase consumedPhase;

    /// Initializes a recorder for one routed event.
    EventTraceRecorder(long sequence, long timestampNanos, EventRouteKind kind, String eventSummary,
                       @Nullable MountId targetId, @Nullable PartId targetPart) {
        this.sequence = sequence;
        this.timestampNanos = timestampNanos;
        this.kind = kind;
        this.eventSummary = eventSummary;
        this.targetId = targetId;
        this.targetPart = targetPart;
    }

    /// Returns the event category for this trace.
    EventRouteKind kind() {
        return kind;
    }

    /// Appends a visited hop and tracks the first widget that stopped propagation or prevented default.
    void recordHop(Widget widget, EventPhase phase, boolean listenerInvoked,
                   boolean stoppedHere, boolean preventedHere, boolean observing) {
        @Nullable PartId hopPart = phase == EventPhase.AT_TARGET ? targetPart : null;
        var id = widget.mountId();
        hops.add(new EventRouteHop(
                id,
                widget.getClass().getSimpleName(),
                widget.semanticName(),
                hopPart,
                phase,
                listenerInvoked,
                stoppedHere,
                preventedHere,
                observing));
        if (stoppedHere || preventedHere) {
            consumed = true;
            if (preventedHere) defaultPrevented = true;
            if (consumedByWidgetId == null) {
                consumedByWidgetId = id;
                consumedPhase = phase;
            }
        }
    }

    /// Marks the trace as consumed by a named pre- or post-route mechanism (for example an accelerator).
    void markConsumed(String tag, @Nullable Widget consumer, @Nullable EventPhase phase, boolean prevented) {
        consumed = true;
        if (prevented) defaultPrevented = true;
        if (!tag.isEmpty()) eventSummary = eventSummary + " [" + tag + "]";
        if (consumedByWidgetId == null && consumer != null && consumer.isMounted()) {
            consumedByWidgetId = consumer.mountId();
            consumedPhase = phase;
        }
    }

    /// Snapshots all recorded state into an immutable {@link EventRouteTrace}.
    EventRouteTrace build() {
        return new EventRouteTrace(
                sequence,
                timestampNanos,
                kind,
                eventSummary,
                targetId,
                consumed,
                defaultPrevented,
                consumedByWidgetId,
                consumedPhase,
                hops);
    }

    /// Formats a concise diagnostic summary for a pointer event.
    static String summarizePointer(PointerEvent event) {
        return String.format(Locale.ROOT, "Pointer %s (%.0f, %.0f) id=%d",
                event.action(), event.x(), event.y(), event.pointerId());
    }

    /// Formats a concise diagnostic summary for a key event.
    static String summarizeKey(KeyEvent event) {
        var sb = new StringBuilder(32);
        sb.append("Key ").append(event.action()).append(' ');
        int mods = event.modifiersMask();
        if ((mods & KeyEvent.CTRL) != 0) sb.append("Ctrl+");
        if ((mods & KeyEvent.ALT) != 0) sb.append("Alt+");
        if ((mods & KeyEvent.SHIFT) != 0) sb.append("Shift+");
        if ((mods & KeyEvent.META) != 0) sb.append("Meta+");
        sb.append(event.physicalKey());
        return sb.toString();
    }

    /// Formats a concise diagnostic summary for a UI navigation intent.
    static String summarizeNavigation(UINavigationEvent event) {
        return "Nav " + event.action() + " (" + event.sourceKind() + ")";
    }

    /// Formats a concise diagnostic summary for a gamepad button event.
    static String summarizeGamepadButton(GamepadButtonEvent event) {
        return "Gamepad " + event.button() + " " + (event.pressed() ? "DOWN" : "UP");
    }

    /// Formats a concise diagnostic summary for a gamepad axis event.
    static String summarizeGamepadAxis(GamepadAxisEvent event) {
        return String.format(Locale.ROOT, "Gamepad %s=%.2f", event.axis(), event.value());
    }
}
