package org.glavo.oruto.base.reactive;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Idempotent, O(1) detachable handle for an effect, listener, or cleanup registration.
@FunctionalInterface
@NotNullByDefault
public interface Subscription extends AutoCloseable {
    /// No-op subscription singleton.
    Subscription EMPTY = () -> {};

    /// Releases the underlying registration. Repeated calls are no-ops.
    void unsubscribe();

    /// Delegates to {@link #unsubscribe()} for {@code try-with-resources} convenience.
    @Override
    default void close() {
        unsubscribe();
    }

    /// Returns a composite subscription releasing {@code this} and {@code other} at most once.
    /// Exceptions from both legs are preserved via suppression.
    default Subscription and(Subscription other) {
        Objects.requireNonNull(other, "other");
        if (this == EMPTY) return other;
        if (other == EMPTY) return this;
        var done = new AtomicBoolean();
        return () -> {
            if (!done.compareAndSet(false, true)) return;
            @Nullable Throwable failure = null;
            try {
                this.unsubscribe();
            } catch (RuntimeException | Error ex) {
                failure = ex;
            }
            try {
                other.unsubscribe();
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
            if (failure instanceof RuntimeException ex) throw ex;
            if (failure instanceof Error ex) throw ex;
        };
    }

    /// Combines zero or more subscriptions into a single idempotent handle, skipping {@link #EMPTY}.
    static Subscription combine(Subscription... subscriptions) {
        return combine(List.of(subscriptions));
    }

    /// Combines a list of subscriptions into a single idempotent handle, skipping {@link #EMPTY}.
    static Subscription combine(List<? extends Subscription> subscriptions) {
        Objects.requireNonNull(subscriptions, "subscriptions");
        Subscription[] active = subscriptions.stream()
                .map(s -> Objects.requireNonNull(s, "subscription"))
                .filter(s -> s != EMPTY)
                .toArray(Subscription[]::new);
        if (active.length == 0) return EMPTY;
        if (active.length == 1) return active[0];
        var done = new AtomicBoolean();
        return () -> {
            if (!done.compareAndSet(false, true)) return;
            @Nullable Throwable failure = null;
            for (int i = active.length - 1; i >= 0; i--) {
                try {
                    active[i].unsubscribe();
                } catch (RuntimeException | Error ex) {
                    if (failure == null) failure = ex;
                    else if (failure != ex) failure.addSuppressed(ex);
                }
            }
            if (failure instanceof RuntimeException ex) throw ex;
            if (failure instanceof Error ex) throw ex;
        };
    }
}
