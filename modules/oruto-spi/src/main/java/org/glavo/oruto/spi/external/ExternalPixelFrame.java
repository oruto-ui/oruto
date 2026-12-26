package org.glavo.oruto.spi.external;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;

import org.glavo.oruto.base.geometry.IntRect;
import java.lang.foreign.MemorySegment;
import java.util.List;

/// Read-only rows. An empty damage list denotes a full update.
@NotNullByDefault
@SuppressWarnings("exports")
public record ExternalPixelFrame(long revision, int width, int height, int strideBytes, GpuTextureFormat format,
                                 boolean premultipliedAlpha, MemorySegment pixels, @Unmodifiable List<IntRect> dirtyRects) {
    /// Rejects truncated rows and damage outside the image.
    public ExternalPixelFrame {
        dirtyRects = List.copyOf(dirtyRects);
        validate(width, height, strideBytes, format, pixels, dirtyRects);
        if (!pixels.isReadOnly()) pixels = pixels.asReadOnly();
    }

    /// Allows trailing padding to be omitted from the last row.
    static void validate(int w, int h, int stride, GpuTextureFormat format, MemorySegment pixels, List<IntRect> rects) {
        long row = (long) w * format.bytesPerPixel();
        if (w <= 0 || h <= 0 || stride < row || pixels.byteSize() < (h - 1L) * stride + row)
            throw new IllegalArgumentException("Invalid pixel span");
        for (int i = 0; i < rects.size(); i++) {
            var r = rects.get(i);
            if (r.isEmpty() || r.x() < 0 || r.y() < 0 || r.right() > w || r.bottom() > h)
                throw new IllegalArgumentException("Invalid dirty rectangle");
        }
    }
}
