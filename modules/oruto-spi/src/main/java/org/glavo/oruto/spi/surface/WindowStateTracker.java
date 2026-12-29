package org.glavo.oruto.spi.surface;

import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Separates native requests from confirmed window state notifications.
@NotNullByDefault
public final class WindowStateTracker implements WindowStateCapability {
    /// Platform transition request.
    private final Consumer<WindowState> request;
    /// Platform size policy.
    private final Consumer<WindowSizeConstraints> resize;
    /// Platform attention request, null to cancel.
    private final Consumer<@Nullable AttentionUrgency> flash;
    /// Confirmed state.
    private WindowState state = WindowState.NORMAL;
    /// Requested bounds.
    private WindowSizeConstraints constraints = WindowSizeConstraints.UNCONSTRAINED;
    /// State subscriber.
    private @Nullable Consumer<WindowState> listener;

    /// Connects platform operations to a single window.
    public WindowStateTracker(Consumer<WindowState> request, Consumer<WindowSizeConstraints> resize,
                              Consumer<@Nullable AttentionUrgency> flash) {
        this.request = request;
        this.resize = resize;
        this.flash = flash;
    }

    /// Publishes only distinct native transitions.
    public void update(WindowState value) {
        if (state == value) return;
        state = Objects.requireNonNull(value);
        if (listener != null) listener.accept(value);
    }

    /// Last confirmed state.
    @Override public WindowState windowState() { return state; }
    /// Delegates a state request.
    @Override public void setWindowState(WindowState value) { request.accept(Objects.requireNonNull(value)); }
    /// Replaces the state subscriber.
    @Override public void setStateListener(@Nullable Consumer<WindowState> value) { listener = value; }
    /// Current bounds.
    @Override public WindowSizeConstraints sizeConstraints() { return constraints; }
    /// Applies new logical bounds.
    @Override public void setSizeConstraints(WindowSizeConstraints value) {
        if (constraints.equals(value)) return;
        constraints = Objects.requireNonNull(value);
        resize.accept(value);
    }
    /// Starts a notification.
    @Override public void requestAttention(AttentionUrgency value) { flash.accept(Objects.requireNonNull(value)); }
    /// Stops a notification.
    @Override public void cancelAttention() { flash.accept(null); }
}
