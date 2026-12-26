package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Attachment initialization for one render pass.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuLoadOp(GpuLoadAction action, Color clearColor) {
    /// Retained contents.
    private static final GpuLoadOp LOAD = new GpuLoadOp(GpuLoadAction.LOAD, Color.TRANSPARENT);
    /// Discarded contents.
    private static final GpuLoadOp DISCARD = new GpuLoadOp(GpuLoadAction.DONT_CARE, Color.TRANSPARENT);

    /// Requires a defined action and color.
    public GpuLoadOp {
        Objects.requireNonNull(action);
        Objects.requireNonNull(clearColor);
    }

    /// Clears the whole attachment before drawing.
    public static GpuLoadOp clear(Color color) {
        return new GpuLoadOp(GpuLoadAction.CLEAR, color);
    }

    /// Preserves existing pixels.
    public static GpuLoadOp load() {
        return LOAD;
    }

    /// Allows discarding existing pixels.
    public static GpuLoadOp dontCare() {
        return DISCARD;
    }
}
