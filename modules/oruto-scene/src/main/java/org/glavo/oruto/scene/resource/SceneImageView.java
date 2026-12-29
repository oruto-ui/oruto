package org.glavo.oruto.scene.resource;

import org.glavo.oruto.base.color.ColorSpace;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed immutable image in any supported {@link ColorSpace} with RGBA8, BGRA8, or RGBA16F rows.
@NotNullByDefault
public record SceneImageView(MemorySegment segment, int width, int height, int strideBytes,
                             ScenePixelFormat pixelFormat, SceneAlphaMode alphaMode, ColorSpace colorSpace) {
    /// Validates layout bounds and restricts access to reads.
    public SceneImageView {
        Objects.requireNonNull(segment, "segment");
        Objects.requireNonNull(pixelFormat, "pixelFormat");
        Objects.requireNonNull(alphaMode, "alphaMode");
        Objects.requireNonNull(colorSpace, "colorSpace");
        if (!pixelFormat.hasAlpha()) {
            throw new IllegalArgumentException("Source images require RGBA8, BGRA8, or RGBA16_FLOAT format");
        }
        if (width <= 0 || height <= 0 || strideBytes < (long) pixelFormat.bytesPerPixel() * width
                || segment.byteSize() < (long) strideBytes * height) {
            throw new IllegalArgumentException("Invalid pixel storage");
        }
        if (!segment.isReadOnly()) segment = segment.asReadOnly();
    }
}
