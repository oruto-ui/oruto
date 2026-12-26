package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.color.ColorSpace;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed image with rows in sRGB or linear sRGB.
@SuppressWarnings("exports")
@NotNullByDefault
public record ImageView(MemorySegment segment, int width, int height, int strideBytes,
                        CpuPixelFormat pixelFormat, CpuAlphaMode alphaMode, ColorSpace colorSpace) {
    /// Validates the span and restricts access to reads.
    public ImageView {
        if (!pixelFormat.hasAlpha()) throw new IllegalArgumentException("Source images require 4-byte RGBA/BGRA format");
        CpuRenderTarget.validate(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace);
        segment = segment.asReadOnly();
    }
}
