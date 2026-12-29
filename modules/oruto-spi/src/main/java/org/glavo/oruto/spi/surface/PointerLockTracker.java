package org.glavo.oruto.spi.surface;

import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Tracks confirmed lock transitions separately from asynchronous requests.
@NotNullByDefault
public final class PointerLockTracker implements PointerLockCapability {
    /// Platform operation.
    private final java.util.function.Predicate<Boolean> request;
    /// Last confirmed state.
    private boolean active;
    /// Current state subscriber.
    private @Nullable Consumer<Boolean> listener;

    /// Connects a native request handler that calls update on confirmation.
    public PointerLockTracker(java.util.function.Predicate<Boolean> request) { this.request = Objects.requireNonNull(request); }
    /// Last confirmed state.
    @Override public boolean isPointerLocked() { return active; }
    /// Requests a change, including cancellation of a pending lock.
    @Override public boolean setPointerLocked(boolean locked) { return request.test(locked); }
    /// Replaces the subscriber.
    @Override public void setPointerLockListener(@Nullable Consumer<Boolean> value) { listener = value; }
    /// Publishes a confirmed transition.
    public boolean update(boolean locked) {
        if (active != locked) {
            active = locked;
            if (listener != null) listener.accept(locked);
        }
        return true;
    }
}
