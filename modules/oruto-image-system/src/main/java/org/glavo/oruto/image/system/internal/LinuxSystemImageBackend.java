package org.glavo.oruto.image.system.internal;

import java.lang.foreign.MemorySegment;
import java.util.List;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Placeholder for optional Linux {@code libgdk_pixbuf-2.0.so.0} decoding (not yet implemented).
@NotNullByDefault
final class LinuxSystemImageBackend implements SystemImageBackend {
    private static final @Unmodifiable List<ImageFormat> FORMATS = List.of();

    private LinuxSystemImageBackend() {}

    /// Always returns {@code null} because GdkPixbuf decoding is not yet implemented, so Linux hosts
    /// fall through cleanly to pure-Java decoders instead of failing with {@link UnsupportedImageFormatException}.
    static @Nullable LinuxSystemImageBackend tryCreate() {
        return null;
    }

    @Override
    public @Unmodifiable List<ImageFormat> supportedFormats() {
        return FORMATS;
    }

    @Override
    public ImageHeader readHeader(ImageFormat format, MemorySegment source) {
        throw new UnsupportedImageFormatException("Linux system image decode is not yet implemented");
    }

    @Override
    public ImageDecodeSession open(ImageFormat format, MemorySegment source, DecodeOptions options) {
        throw new UnsupportedImageFormatException("Linux system image decode unavailable for " + format.id());
    }
}
