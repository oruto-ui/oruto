package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed writable target. Keep storage alive and exclusive throughout rendering.
@NotNullByDefault
public final class CPURenderTarget {
    /// Borrowed writable storage.
    private final MemorySegment segment;
    /// Width in physical pixels.
    private final int width;
    /// Height in physical pixels.
    private final int height;
    /// Byte distance between scanlines.
    private final int strideBytes;
    /// Byte order of pixel channels.
    private final ScenePixelFormat pixelFormat;
    /// Stored alpha convention.
    private final SceneAlphaMode alphaMode;
    /// Transfer curve for stored RGB.
    private final ColorSpace colorSpace;

    /// Ordered dithering for reduced precision outputs.
    private final boolean dither;

    /// Whether ordered dithering was requested.
    public boolean dither() { return dither; }

    /// Validates the packed span before borrowing it.
    private CPURenderTarget(MemorySegment segment, int width, int height, int strideBytes,
                        ScenePixelFormat pixelFormat, SceneAlphaMode alphaMode, ColorSpace colorSpace, boolean dither) {
        this.dither = dither;
        validate(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace);
        if (segment.isReadOnly()) throw new IllegalArgumentException("Read-only target");
        this.segment = segment;
        this.width = width;
        this.height = height;
        this.strideBytes = strideBytes;
        this.pixelFormat = pixelFormat;
        this.alphaMode = alphaMode;
        this.colorSpace = colorSpace;
    }

    /// Checks a source or destination image without creating a slice.
    static void validate(MemorySegment segment, int width, int height, int strideBytes,
                        ScenePixelFormat pixelFormat, SceneAlphaMode alphaMode, ColorSpace colorSpace) {
        Objects.requireNonNull(pixelFormat);
        Objects.requireNonNull(alphaMode);
        if (!pixelFormat.hasAlpha() && alphaMode != SceneAlphaMode.OPAQUE)
            throw new IllegalArgumentException("Opaque alpha mode required for " + pixelFormat);
        if (width <= 0 || height <= 0 || strideBytes < (long) pixelFormat.bytesPerPixel() * width || segment.byteSize() < (long) strideBytes * height) {
            throw new IllegalArgumentException("Invalid pixel storage");
        }
        Objects.requireNonNull(colorSpace);
        if (!pixelFormat.hasAlpha() && colorSpace != ColorSpace.SRGB && colorSpace != ColorSpace.LINEAR_SRGB) {
            throw new IllegalArgumentException("Expected sRGB or linear sRGB for " + pixelFormat);
        }
    }

    /// Borrows storage with dithering enabled by default only for RGB565.
    public static CPURenderTarget of(MemorySegment segment, int width, int height, int strideBytes,
                        ScenePixelFormat pixelFormat, SceneAlphaMode alphaMode, ColorSpace colorSpace) {
        return of(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace,
                pixelFormat == ScenePixelFormat.RGB565);
    }

    /// Wraps storage with explicit ordered dithering for RGB565 or luminance output.
    public static CPURenderTarget of(MemorySegment segment, int width, int height, int strideBytes,
                        ScenePixelFormat pixelFormat, SceneAlphaMode alphaMode, ColorSpace colorSpace, boolean dither) {
        return new CPURenderTarget(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace, dither);
    }

    /// Borrowed writable storage.
    public MemorySegment segment() {
        return segment;
    }

    /// Width in physical pixels.
    public int width() {
        return width;
    }

    /// Height in physical pixels.
    public int height() {
        return height;
    }

    /// Byte distance between scanlines.
    public int strideBytes() {
        return strideBytes;
    }

    /// Byte order of pixel channels.
    public ScenePixelFormat pixelFormat() {
        return pixelFormat;
    }

    /// Stored alpha convention.
    public SceneAlphaMode alphaMode() {
        return alphaMode;
    }

    /// Transfer curve for stored RGB.
    public ColorSpace colorSpace() {
        return colorSpace;
    }
}
