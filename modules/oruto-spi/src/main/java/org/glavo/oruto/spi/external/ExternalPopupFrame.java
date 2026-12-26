package org.glavo.oruto.spi.external;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;

import org.glavo.oruto.base.geometry.Rect;
import java.lang.foreign.MemorySegment;
import java.util.List;

/// Offscreen popup in the view's local logical space.
@NotNullByDefault
@SuppressWarnings("exports")
public record ExternalPopupFrame(long revision, Rect logicalBounds, int width, int height, int strideBytes,
                                 GpuTextureFormat format, boolean premultipliedAlpha, MemorySegment pixels) {
    /// Requires valid bounds and complete rows.
    public ExternalPopupFrame {
        java.util.Objects.requireNonNull(logicalBounds);
        ExternalPixelFrame.validate(width, height, strideBytes, format, pixels, List.of());
        if (!pixels.isReadOnly()) pixels = pixels.asReadOnly();
    }
    /// Resolves this popup as a full image.
    public ExternalPixelFrame asPixels() {
        return new ExternalPixelFrame(revision, width, height, strideBytes, format, premultipliedAlpha, pixels, List.of());
    }
}
