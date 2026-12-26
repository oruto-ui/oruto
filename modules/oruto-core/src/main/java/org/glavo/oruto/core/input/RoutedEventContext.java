package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Borrowed for synchronous delivery only. Retain the event snapshot, never this cursor.
@SuppressWarnings("exports")
@NotNullByDefault
public final class RoutedEventContext<E> {
    /// Writer that may borrow the cursor.
    private final Thread writer = Thread.currentThread();
    /// Current event, cleared on completion.
    private @Nullable E event;
    /// Original target for the complete route.
    private @Nullable Widget target;
    /// Handler currently executing.
    private @Nullable Widget current;
    /// Logical subpart under the pointer or keyboard focus.
    private @Nullable PartId part;
    /// Direction of the current visit.
    private EventPhase phase = EventPhase.AT_TARGET;
    /// Whether to skip subsequent listeners.
    private boolean stopped;
    /// Whether to suppress target behavior.
    private boolean prevented;

    /// Owned by one dispatcher.
    RoutedEventContext() {}

    /// Starts a new route at the resolved target.
    void begin(E event, Widget target, @Nullable PartId part) {
        this.event = event;
        this.target = target;
        this.part = part;
        stopped = prevented = false;
        visit(target, EventPhase.AT_TARGET);
    }

    /// Advances between handlers without changing the event.
    void visit(Widget widget, EventPhase phase) {
        current = widget;
        this.phase = phase;
    }

    /// Releases all references even if a handler throws.
    void end() {
        event = null;
        target = current = null;
        part = null;
    }

    /// Rejects callers outside the synchronous route.
    private void check() {
        if (event == null || Thread.currentThread() != writer) throw new IllegalStateException("Inactive event cursor");
    }

    /// Listener owner.
    public Widget currentTarget() {
        check();
        return Objects.requireNonNull(current);
    }

    /// Original target.
    public Widget target() {
        check();
        return Objects.requireNonNull(target);
    }

    /// Original logical part, if any.
    public @Nullable PartId targetPartId() {
        check();
        return part;
    }

    /// Current routing phase.
    public EventPhase phase() {
        check();
        return phase;
    }

    /// Unmodified device event.
    public E event() {
        check();
        return Objects.requireNonNull(event);
    }

    /// Ends listener traversal without suppressing the default behavior.
    public void stopPropagation() {
        check();
        stopped = true;
    }

    /// Suppresses the default behavior without affecting listener traversal.
    public void preventDefault() {
        check();
        prevented = true;
    }

    /// Whether traversal has been stopped.
    public boolean isPropagationStopped() {
        check();
        return stopped;
    }

    /// Whether target behavior was suppressed.
    public boolean isDefaultPrevented() {
        check();
        return prevented;
    }
}
