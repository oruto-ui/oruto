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

/// Stateless pure-Java Windows ICO multi-image icon decoder supporting DIB+AND and embedded PNG entries.
@NotNullByDefault
public final class ICOImageDecoder implements ImageDecoder {
    /// Shared stateless ICO decoder instance.
    public static final ICOImageDecoder INSTANCE = new ICOImageDecoder();

    /// Creates a stateless ICO decoder.
    public ICOImageDecoder() {}

    /// Identifies the ICO format.
    @Override
    public ImageFormat format() {
        return ImageFormat.ICO;
    }

    /// Declares multi-image entry selection support.
    @Override
    public @Unmodifiable Set<CodecCapability> capabilities() {
        return Set.of(CodecCapability.MULTI_IMAGE);
    }

    /// Length of the {@code 00 00 01 00} signature prefix.
    @Override
    public int maxSignatureBytes() {
        return 4;
    }

    /// Tests for the exact {@code 00 00 01 00} ICO magic bytes.
    @Override
    public boolean matchesSignature(MemorySegment prefix) {
        return ICOContainer.matchesSignature(prefix, ICOContainer.TYPE_ICO);
    }

    /// Reads directory metadata and selects the primary (largest area, highest bit depth) entry.
    @Override
    public ImageHeader readHeader(MemorySegment source) {
        return ICOContainer.parseDirectory(source.asReadOnly(), format(), ICOContainer.TYPE_ICO, null).imageHeader();
    }

    /// Opens a multi-image decoding session where frame {@code 0} yields the primary entry
    /// and {@link ImageDecodeSession#decodeEntry(int)} addresses directory entries directly.
    @Override
    public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
        return ICOContainer.openSession(source, format(), ICOContainer.TYPE_ICO, options);
    }
}
