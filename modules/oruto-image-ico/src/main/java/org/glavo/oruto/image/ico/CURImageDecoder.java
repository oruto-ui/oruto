package org.glavo.oruto.image.ico;

import java.lang.foreign.MemorySegment;
import java.util.Set;
import org.glavo.oruto.image.CodecCapability;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.ImageHeader;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Stateless pure-Java Windows CUR multi-image cursor decoder preserving hotspot metadata per entry.
@NotNullByDefault
public final class CURImageDecoder implements ImageDecoder {
    /// Shared stateless CUR decoder instance.
    public static final CURImageDecoder INSTANCE = new CURImageDecoder();

    /// Creates a stateless CUR decoder.
    public CURImageDecoder() {}

    /// Identifies the CUR cursor format.
    @Override
    public ImageFormat format() {
        return ImageFormat.CUR;
    }

    /// Declares multi-image entry selection support.
    @Override
    public @Unmodifiable Set<CodecCapability> capabilities() {
        return Set.of(CodecCapability.MULTI_IMAGE);
    }

    /// Length of the {@code 00 00 02 00} signature prefix.
    @Override
    public int maxSignatureBytes() {
        return 4;
    }

    /// Tests for the exact {@code 00 00 02 00} CUR magic bytes.
    @Override
    public boolean matchesSignature(MemorySegment prefix) {
        return ICOContainer.matchesSignature(prefix, ICOContainer.TYPE_CUR);
    }

    /// Reads directory metadata including cursor hotspots and selects the primary entry.
    @Override
    public ImageHeader readHeader(MemorySegment source) {
        return ICOContainer.parseDirectory(source.asReadOnly(), format(), ICOContainer.TYPE_CUR, null).imageHeader();
    }

    /// Opens a multi-image decoding session where frame {@code 0} yields the primary entry
    /// and {@link ImageDecodeSession#decodeEntry(int)} addresses directory entries directly.
    @Override
    public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
        return ICOContainer.openSession(source, format(), ICOContainer.TYPE_CUR, options);
    }
}
