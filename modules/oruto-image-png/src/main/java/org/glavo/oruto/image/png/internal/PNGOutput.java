package org.glavo.oruto.image.png.internal;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.image.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.image.png.internal.PNG.*;

/// Validated destination and allocation policy shared by frames and snapshots.
@NotNullByDefault
public record PNGOutput(DecodeOptions options, IntRect crop, PixelFormat format, AlphaMode alpha, ColorSpace space) {
    /// Checks the encoded image as well as the requested destination.
    public static PNGOutput plan(PNGMetadata info, ImageHeader header, DecodeOptions options) {
        int width = header.width(), height = header.height();
        var format = Objects.requireNonNullElse(options.preferredPixelFormat(), header.naturalPixelFormat());
        var alpha = Objects.requireNonNullElse(options.preferredAlphaMode(), header.alphaMode());
        int bytes = Math.max(format.bytesPerPixel(), header.naturalPixelFormat().bytesPerPixel());
        if (width > options.maxDimension() || height > options.maxDimension()
                || (long) width * height > options.maxPixelBytes() / bytes) {
            throw new ImageLimitExceededException("PNG exceeds full image limits");
        }
        if (format == PixelFormat.RGBA16_FLOAT || (format == PixelFormat.R8_UNORM
                && (info.type != 0 || header.alphaMode() != AlphaMode.OPAQUE))) {
            throw new UnsupportedImageFormatException("Unsupported PNG output format");
        }
        if (alpha == AlphaMode.OPAQUE && header.alphaMode() != AlphaMode.OPAQUE) {
            throw new UnsupportedImageFormatException("Cannot discard PNG alpha");
        }
        var bounds = new IntRect(0, 0, width, height);
        var crop = Objects.requireNonNullElse(options.sourceRegion(), bounds);
        if (crop.isEmpty() || !bounds.contains(crop)) {
            throw new IllegalArgumentException("Invalid PNG source region");
        }
        long stride = options.allocator().minStrideBytes(crop.width(), format);
        if (stride > options.maxPixelBytes() / crop.height() || stride > Integer.MAX_VALUE
                || format.minStrideBytes(crop.width()) > Integer.MAX_VALUE - 8) {
            throw new ImageLimitExceededException("PNG output exceeds decode limits");
        }
        var space = Objects.requireNonNullElse(header.colorInfo().colorSpace(), ColorSpace.SRGB);
        return new PNGOutput(options, crop, format, alpha, space);
    }

    /// Verifies the returned layout even for custom allocators with unknown padding.
    PixelBuffer allocate() {
        check(options.cancellationToken());
        var buffer = options.allocator().allocate(crop.width(), crop.height(), format, alpha, space);
        try {
            check(options.cancellationToken());
            if (buffer.byteSize() > options.maxPixelBytes()) {
                throw new ImageLimitExceededException("PNG buffer exceeds decode budget");
            }
            if (buffer.width() != crop.width() || buffer.height() != crop.height()
                    || buffer.pixelFormat() != format || buffer.alphaMode() != alpha
                    || buffer.colorSpace() != space || buffer.segment().isReadOnly()) {
                throw new IllegalArgumentException("Allocator returned incompatible PNG buffer");
            }
            return buffer;
        } catch (RuntimeException | Error failure) {
            buffer.close();
            throw failure;
        }
    }
}
