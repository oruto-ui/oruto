package org.glavo.oruto.theme.material3.component;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-snackbar FIFO queue controller powering {@link M3SnackbarHost} and {@link M3SnackbarHostWidget}.
@NotNullByDefault
public final class M3SnackbarController {
    /// Internal identity-bearing queue record distinguishing consecutive identical requests.
    @NotNullByDefault
    static final class Entry {
        /// Immutable request payload.
        final M3SnackbarRequest request;
        /// Completion handle resolved once dismissed or acted upon.
        final CompletableFuture<M3SnackbarResult> future = new CompletableFuture<>();

        Entry(M3SnackbarRequest request) {
            this.request = request;
        }
    }

    /// Pending FIFO requests waiting behind the active snackbar.
    private final ArrayDeque<Entry> queue = new ArrayDeque<>();
    /// Signal publishing the currently visible request (or {@code null} when idle).
    private final Signal<@Nullable M3SnackbarRequest> current = Signal.of(null);
    /// Identity-bearing active entry signal observed by {@link M3SnackbarHostWidget}.
    private final Signal<@Nullable Entry> activeEntry = Signal.of(null);

    /// Creates an empty snackbar controller.
    public M3SnackbarController() {}

    /// Enqueues {@code request} (or replaces the active snackbar immediately when {@link M3SnackbarRequest#replaceCurrent()} is {@code true}).
    public CompletableFuture<M3SnackbarResult> show(M3SnackbarRequest request) {
        Objects.requireNonNull(request, "request");
        var entry = new Entry(request);
        @Nullable Entry previous = activeEntry.peek();
        if (request.replaceCurrent() && previous != null) {
            activeEntry.set(entry);
            current.set(entry.request);
            previous.future.complete(M3SnackbarResult.DISMISSED);
        } else if (previous == null) {
            activeEntry.set(entry);
            current.set(entry.request);
        } else {
            queue.addLast(entry);
        }
        return entry.future;
    }

    /// Convenience overload enqueueing a short message-only snackbar.
    public CompletableFuture<M3SnackbarResult> show(String message) {
        return show(M3SnackbarRequest.of(message));
    }

    /// Convenience overload enqueueing an indefinite snackbar with an action button.
    public CompletableFuture<M3SnackbarResult> show(String message, String actionLabel) {
        return show(M3SnackbarRequest.of(message, actionLabel));
    }

    /// Dismisses the currently active snackbar with {@link M3SnackbarResult#DISMISSED} and advances the queue.
    public void dismissCurrent() {
        completeCurrent(M3SnackbarResult.DISMISSED);
    }

    /// Completes the currently active snackbar with {@link M3SnackbarResult#ACTION_PERFORMED} and advances the queue.
    public void performCurrentAction() {
        completeCurrent(M3SnackbarResult.ACTION_PERFORMED);
    }

    /// Cancels all pending queued requests with {@link M3SnackbarResult#DISMISSED} without dismissing the active snackbar.
    public void clearQueue() {
        while (!queue.isEmpty()) {
            queue.removeFirst().future.complete(M3SnackbarResult.DISMISSED);
        }
    }

    /// Returns a read-only signal containing the currently displayed request, or {@code null} when none is active.
    public ReadableSignal<@Nullable M3SnackbarRequest> current() {
        return current;
    }

    /// Returns the number of pending requests queued behind the active snackbar.
    public int queuedCount() {
        return queue.size();
    }

    /// Internal signal exposing entry identity so identical consecutive requests restart timers cleanly.
    ReadableSignal<@Nullable Entry> activeEntrySignal() {
        return activeEntry;
    }

    /// Completes {@code entry} only if it is still the active entry, preventing stale timer callbacks from advancing newer items.
    void completeEntry(Entry entry, M3SnackbarResult result) {
        if (activeEntry.peek() == entry) {
            completeCurrent(result);
        }
    }

    /// Resolves the active entry and promotes the next queued FIFO request if present.
    private void completeCurrent(M3SnackbarResult result) {
        @Nullable Entry finished = activeEntry.peek();
        if (finished == null) return;
        @Nullable Entry next = queue.pollFirst();
        activeEntry.set(next);
        current.set(next == null ? null : next.request);
        finished.future.complete(result);
    }
}
