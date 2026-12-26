package org.glavo.oruto.image.spi;

import org.glavo.oruto.image.CodecCapability;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.ImageHeader;
import java.lang.foreign.MemorySegment;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Stateless decoder borrowing read-only input for the session lifetime.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ImageDecoder {
    /// Recognized format.
    ImageFormat format();

    /// Optional features supported natively.
    @Unmodifiable Set<CodecCapability> capabilities();

    /// Maximum prefix size needed for identification.
    int maxSignatureBytes();

    /// Tests a possibly incomplete prefix.
    boolean matchesSignature(MemorySegment prefix);

    /// Reads metadata without allocating pixels.
    ImageHeader readHeader(MemorySegment source);

    /// Opens a new independent cursor.
    ImageDecodeSession open(MemorySegment source, DecodeOptions options);

    /// By default waits for complete input before opening a regular session.
    default IncrementalDecodeSession openIncremental(DecodeOptions options) {
        return new BufferedDecodeSession(this, options);
    }
}
