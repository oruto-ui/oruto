package org.glavo.oruto.font.internal;

import org.glavo.oruto.font.internal.brotli.Decode;

import org.jetbrains.annotations.*;
import org.glavo.oruto.font.CorruptFontException;

/// Decodes exactly one bounded web-font stream.
@NotNullByDefault
public final class BrotliDecoder {
    private BrotliDecoder() {}

    /// Rejects both underflow and overflow of the declared table payload.
    public static byte[] decode(byte[] data, int size) {
        if (size < 0 || size > Sfnt.LIMIT) throw new CorruptFontException("Invalid Brotli size");
        try {
            return Decode.decompress(data, size);
        } catch (RuntimeException malformed) {
            throw new CorruptFontException("Invalid Brotli stream: " + malformed.getMessage());
        }
    }
}
