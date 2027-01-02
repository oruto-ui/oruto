package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed writable target. Keep storage alive and exclusive throughout rendering.
@NotNullByDefault
public final class CPURenderTarget {
    /// Borrowed writable storage.
    private final MemorySegment segment;
    /// Rendered width in physical pixels.
    private final int width;
    /// Rendered height in physical pixels.
    private final int height;
    /// Byte distance between physical scanout rows.
    private final int strideBytes;
    /// Byte order of pixel channels.
    private final ScenePixelFormat pixelFormat;
    /// Stored alpha convention.
    private final SceneAlphaMode alphaMode;
    /// Transfer curve for stored RGB.
    private final ColorSpace colorSpace;
    /// Clockwise rotation applied when flushing rendered tiles into scanout storage.
    private final SurfaceRotation rotation;

    /// Ordered dithering for reduced precision outputs.
    private final boolean dither;

    /// Whether ordered dithering was requested.
    public boolean dither() { return dither; }

    /// Clockwise rotation applied when writing rendered pixels into {@link #segment()}.
    public SurfaceRotation rotation() { return rotation; }

    /// Validates the packed span before borrowing it.
    private CPURenderTarget(MemorySegment segment, int width, int height, int strideBytes,
                        ScenePixelFormat pixelFormat, SceneAlphaMode alphaMode, ColorSpace colorSpace,
                        boolean dither, SurfaceRotation rotation) {
        this.dither = dither;
        this.rotation = Objects.requireNonNull(rotation);
        validate(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace, rotation);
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
        validate(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace, SurfaceRotation.DEGREES_0);
    }

    /// Checks storage capacity for the rotated scanout extent of a rendered frame.
    static void validate(MemorySegment segment, int width, int height, int strideBytes,
                        ScenePixelFormat pixelFormat, SceneAlphaMode alphaMode, ColorSpace colorSpace,
                        SurfaceRotation rotation) {
        Objects.requireNonNull(pixelFormat);
        Objects.requireNonNull(alphaMode);
        Objects.requireNonNull(rotation);
        if (!pixelFormat.hasAlpha() && alphaMode != SceneAlphaMode.OPAQUE)
            throw new IllegalArgumentException("Opaque alpha mode required for " + pixelFormat);
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid pixel storage");
        }
        int scanoutWidth = rotation.scanoutWidth(width, height);
        int scanoutHeight = rotation.scanoutHeight(width, height);
        if (strideBytes < pixelFormat.packedRowBytes(scanoutWidth)
                || segment.byteSize() < (long) strideBytes * scanoutHeight) {
            throw new IllegalArgumentException("Invalid pixel storage");
        }
        Objects.requireNonNull(colorSpace);
        if (!pixelFormat.hasAlpha() && colorSpace != ColorSpace.SRGB && colorSpace != ColorSpace.LINEAR_SRGB) {
            throw new IllegalArgumentException("Expected sRGB or linear sRGB for " + pixelFormat);
        }
    }

    /// Maps a software presentation layout to its matching scene pixel format.
    static ScenePixelFormat toSceneFormat(SoftwarePixelLayout layout) {
        return switch (layout) {
            case RGBA8_UNORM -> ScenePixelFormat.RGBA8_UNORM;
            case BGRA8_UNORM -> ScenePixelFormat.BGRA8_UNORM;
            case RGB565 -> ScenePixelFormat.RGB565;
            case RGB565_SWAPPED -> ScenePixelFormat.RGB565_SWAPPED;
            case L8_UNORM -> ScenePixelFormat.L8_UNORM;
            case I1 -> ScenePixelFormat.I1;
            case I2 -> ScenePixelFormat.I2;
            case I4 -> ScenePixelFormat.I4;
        };
    }

    /// Borrows storage with dithering enabled by default for RGB565 and RGB565_SWAPPED.
    public static CPURenderTarget of(MemorySegment segment, int width, int height, int strideBytes,
                        ScenePixelFormat pixelFormat, SceneAlphaMode alphaMode, ColorSpace colorSpace) {
        return of(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace,
                pixelFormat == ScenePixelFormat.RGB565 || pixelFormat == ScenePixelFormat.RGB565_SWAPPED,
                SurfaceRotation.DEGREES_0);
    }

    /// Wraps storage with explicit ordered dithering for reduced-precision outputs.
    public static CPURenderTarget of(MemorySegment segment, int width, int height, int strideBytes,
                        ScenePixelFormat pixelFormat, SceneAlphaMode alphaMode, ColorSpace colorSpace, boolean dither) {
        return new CPURenderTarget(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace,
                dither, SurfaceRotation.DEGREES_0);
    }

    /// Wraps storage with explicit ordered dithering and clockwise scanout rotation.
    public static CPURenderTarget of(MemorySegment segment, int width, int height, int strideBytes,
                        ScenePixelFormat pixelFormat, SceneAlphaMode alphaMode, ColorSpace colorSpace,
                        boolean dither, SurfaceRotation rotation) {
        return new CPURenderTarget(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace,
                dither, rotation);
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
