package org.glavo.oruto.core.focus;

import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Opts a focused control into explicit directional and rotary adjustment.
@NotNullByDefault
public interface FocusEditable {
    /// Selects which non-pointer input devices may enter edit mode on {@code CONFIRM}.
    @NotNullByDefault
    enum EditModeTrigger {
        /// Both rotary encoders and gamepads/remotes enter edit mode on {@code CONFIRM}.
        ALL_NON_POINTER,
        /// Only rotary encoders enter edit mode on {@code CONFIRM}; gamepads/remotes activate directly.
        ROTARY_ONLY
    }

    /// Whether the part, or the whole widget for null, accepts edit mode.
    default boolean supportsEditMode(@Nullable PartId part) { return true; }

    /// Returns which non-pointer input devices enter edit mode on {@code CONFIRM}.
    default EditModeTrigger editModeTrigger(@Nullable PartId part) { return EditModeTrigger.ALL_NON_POINTER; }

    /// Adjusts by signed steps. A handled step remains consumed at the limits.
    boolean handleEditStep(@Nullable PartId part, int delta);

    /// Optional 2D directional edit adjustment; returns {@code false} to fall back to {@link #handleEditStep}.
    default boolean handleEditStep2D(@Nullable PartId part, int dx, int dy) { return false; }

    /// Optional high-resolution rotary adjustment in fractional detents; returns false to fall back to integer steps.
    default boolean handleRotaryDelta(@Nullable PartId part, float deltaDetents) { return false; }
}
