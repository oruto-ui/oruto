package org.glavo.oruto.spi.host;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Thread-safe reusable {@link AppActivationCapability} that buffers cold-start activation events
/// until a listener is installed and drains them in FIFO order upon registration.
@NotNullByDefault
public final class AppActivationQueue implements AppActivationCapability, AutoCloseable {
    /// Maximum number of activation events retained before listener registration.
    private static final int MAX_PENDING = 64;

    /// Guards {@link #pending}, {@link #listener}, and {@link #closed}.
    private final Object lock = new Object();
    /// Cold-start events waiting for the first listener registration.
    private final ArrayDeque<AppActivationEvent> pending = new ArrayDeque<>();
    /// Currently attached activation listener, or {@code null} when detached.
    private @Nullable Consumer<AppActivationEvent> listener;
    /// Prevents further buffering or delivery after host teardown.
    private boolean closed;

    /// Creates an empty activation queue.
    public AppActivationQueue() {}

    /// Delivers {@code event} immediately to the installed listener, or buffers it for cold-start drain.
    public void emit(AppActivationEvent event) {
        Objects.requireNonNull(event, "event");
        @Nullable Consumer<AppActivationEvent> target;
        synchronized (lock) {
            if (closed) return;
            target = listener;
            if (target == null) {
                if (pending.size() >= MAX_PENDING) pending.pollFirst();
                pending.addLast(event);
                return;
            }
        }
        target.accept(event);
    }

    /// Replaces or clears the listener. Installing a non-{@code null} listener immediately drains queued events.
    @Override
    public void setListener(@Nullable Consumer<AppActivationEvent> listener) {
        @Nullable List<AppActivationEvent> drained = null;
        synchronized (lock) {
            if (closed) return;
            this.listener = listener;
            if (listener != null && !pending.isEmpty()) {
                drained = List.copyOf(pending);
                pending.clear();
            }
        }
        if (listener != null && drained != null) {
            for (var event : drained) {
                listener.accept(event);
            }
        }
    }

    /// Returns the number of currently buffered pending events.
    public int pendingCount() {
        synchronized (lock) {
            return pending.size();
        }
    }

    /// Clears all buffered events and detaches any listener permanently.
    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
            listener = null;
            pending.clear();
        }
    }
}
