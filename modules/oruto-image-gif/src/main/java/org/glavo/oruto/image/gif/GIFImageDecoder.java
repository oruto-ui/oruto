package org.glavo.oruto.image.gif;

import java.lang.foreign.MemorySegment;
import java.util.Set;
import org.glavo.oruto.image.CodecCapability;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.ImageHeader;
import org.glavo.oruto.image.gif.internal.GIFDecodeSession;
import org.glavo.oruto.image.gif.internal.GIFIncrementalDecodeSession;
import org.glavo.oruto.image.gif.internal.GIFParser;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.glavo.oruto.image.spi.IncrementalDecodeSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java GIF87a and GIF89a image decoder supporting animation, disposal modes 0..3,
/// 4-pass interlacing, deferred-clear LZW, and progressive incremental decoding.
@NotNullByDefault
public final class GIFImageDecoder implements ImageDecoder {
    /// Shared stateless decoder instance.
    public static final GIFImageDecoder INSTANCE = new GIFImageDecoder();
    /// Advertised optional decoder capabilities.
    private static final @Unmodifiable Set<CodecCapability> CAPABILITIES =
            Set.of(CodecCapability.ANIMATED, CodecCapability.INCREMENTAL_DECODE);

    /// Creates a stateless GIF decoder.
    public GIFImageDecoder() {}

    /// Recognizes {@link ImageFormat#GIF}.
    @Override
    public ImageFormat format() {
        return ImageFormat.GIF;
    }

    /// Supports animation and streaming incremental decoding.
    @Override
    public @Unmodifiable Set<CodecCapability> capabilities() {
        return CAPABILITIES;
    }

    /// Exact length of the ASCII {@code GIF87a} / {@code GIF89a} signature.
    @Override
    public int maxSignatureBytes() {
        return GIFParser.SIGNATURE_BYTES;
    }

    /// Checks whether {@code prefix} starts with {@code GIF87a} or {@code GIF89a}.
    @Override
    public boolean matchesSignature(MemorySegment prefix) {
        return GIFParser.matchesSignature(prefix);
    }

    /// Scans container metadata and frame directory without executing LZW decompression.
    @Override
    public ImageHeader readHeader(MemorySegment source) {
        return GIFParser.scan(source.asReadOnly(), DecodeOptions.defaults()).header();
    }

    /// Opens an independent decode session over {@code source} honoring {@code options}.
    @Override
    public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
        return new GIFDecodeSession(source, options);
    }

    /// Opens a streaming incremental decode session accepting cumulative input prefixes.
    @Override
    public IncrementalDecodeSession openIncremental(DecodeOptions options) {
        return new GIFIncrementalDecodeSession(options);
    }
}
