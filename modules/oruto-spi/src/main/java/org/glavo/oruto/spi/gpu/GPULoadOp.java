package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Attachment initialization for one render pass.
@NotNullByDefault
public record GPULoadOp(GPULoadAction action, Color clearColor) {
    /// Retained contents.
    private static final GPULoadOp LOAD = new GPULoadOp(GPULoadAction.LOAD, Color.TRANSPARENT);
    /// Discarded contents.
    private static final GPULoadOp DISCARD = new GPULoadOp(GPULoadAction.DONT_CARE, Color.TRANSPARENT);

    /// Requires a defined action and color.
    public GPULoadOp {
        Objects.requireNonNull(action);
        Objects.requireNonNull(clearColor);
    }

    /// Clears the whole attachment before drawing.
    public static GPULoadOp clear(Color color) {
        return new GPULoadOp(GPULoadAction.CLEAR, color);
    }

    /// Preserves existing pixels.
    public static GPULoadOp load() {
        return LOAD;
    }

    /// Allows discarding existing pixels.
    public static GPULoadOp dontCare() {
        return DISCARD;
    }
}
