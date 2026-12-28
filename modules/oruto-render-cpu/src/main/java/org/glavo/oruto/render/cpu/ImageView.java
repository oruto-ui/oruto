package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.color.ColorSpace;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed image in any supported {@link ColorSpace} with RGBA/BGRA 8-bit or RGBA16F rows.
@NotNullByDefault
public record ImageView(MemorySegment segment, int width, int height, int strideBytes,
                        CpuPixelFormat pixelFormat, CpuAlphaMode alphaMode, ColorSpace colorSpace) {
    /// Validates the span and restricts access to reads.
    public ImageView {
        if (!pixelFormat.hasAlpha()) {
            throw new IllegalArgumentException("Source images require RGBA8, BGRA8, or RGBA16_FLOAT format");
        }
        CpuRenderTarget.validate(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace);
        segment = segment.asReadOnly();
    }
}
