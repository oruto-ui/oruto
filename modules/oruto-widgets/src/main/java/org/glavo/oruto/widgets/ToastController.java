package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.reactive.*;
import java.util.List;
import java.util.Objects;

/// UI-thread FIFO of visible and queued notifications.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ToastController {
    /// Immutable FIFO snapshots including waiting requests.
    private final Signal<List<ToastEntry>> entries = Signal.of(List.of());
    /// Monotonic source of dismissal handles.
    private long sequence;

    /// Creates an empty queue.
    public ToastController() {}

    /// Enqueues a request and returns its dismissal handle.
    public long show(ToastRequest request) {
        var entry = new ToastEntry(++sequence, Objects.requireNonNull(request));
        var next = new java.util.ArrayList<>(entries.peek());
        next.add(entry);
        entries.set(List.copyOf(next));
        return entry.id();
    }

    /// Removes a request if still pending or visible.
    public void dismiss(long id) {
        var current = entries.peek();
        var next = current.stream().filter(t -> t.id() != id).toList();
        if (next.size() != current.size()) entries.set(next);
    }
    /// Dismisses all active and queued requests.
    public void clear() { entries.set(List.of()); }
    /// Observes all requests in arrival order.
    public ReadableSignal<@Unmodifiable List<ToastEntry>> activeToasts() { return entries; }
}
