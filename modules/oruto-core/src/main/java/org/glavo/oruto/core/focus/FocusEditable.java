package org.glavo.oruto.core.focus;

import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Opts a focused control into explicit directional and rotary adjustment.
@NotNullByDefault
public interface FocusEditable {
    /// Whether the part, or the whole widget for null, accepts edit mode.
    default boolean supportsEditMode(@Nullable PartId part) { return true; }

    /// Adjusts by signed steps. A handled step remains consumed at the limits.
    boolean handleEditStep(@Nullable PartId part, int delta);

    /// Optional high-resolution rotary adjustment in fractional detents; returns false to fall back to integer steps.
    default boolean handleRotaryDelta(@Nullable PartId part, float deltaDetents) { return false; }
}
