package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Pointer dragging behavior for {@link ArcSliderWidget}.
@NotNullByDefault
public enum ArcDragMode {
    /// Tracks the pointer's polar angle along the arc circumference with gap wrap-jump protection.
    CIRCULAR,
    /// Adjusts the value smoothly from vertical pointer travel ({@code Shift} enables {@code 0.1x} fine-tuning).
    VERTICAL_LINEAR,
    /// Uses {@link #CIRCULAR} for touch pointers and {@link #VERTICAL_LINEAR} for mouse and pen input.
    AUTO
}
