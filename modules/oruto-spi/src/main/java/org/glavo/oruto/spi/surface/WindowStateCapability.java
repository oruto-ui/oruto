package org.glavo.oruto.spi.surface;

import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Top-level window controls. The platform may reject or defer a request.
@NotNullByDefault
public interface WindowStateCapability {
    /// Last observed native state.
    WindowState windowState();
    /// Requests a transition.
    void setWindowState(WindowState state);
    /// Replaces the change receiver.
    default void setStateListener(@Nullable Consumer<WindowState> listener) {}
    /// Current client size limits.
    default WindowSizeConstraints sizeConstraints() { return WindowSizeConstraints.UNCONSTRAINED; }
    /// Requests client size limits.
    default void setSizeConstraints(WindowSizeConstraints constraints) { Objects.requireNonNull(constraints); }
    /// Attracts attention without taking focus.
    default void requestAttention(AttentionUrgency urgency) { Objects.requireNonNull(urgency); }
    /// Clears an outstanding attention request.
    default void cancelAttention() {}
}
