package org.glavo.oruto.image.png.internal;

import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.image.*;
import java.lang.foreign.MemorySegment;
import java.util.zip.CRC32;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.image.DecodeStepKind.*;
import static org.glavo.oruto.image.png.internal.PNG.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Monotonic chunk cursor. Offsets remain valid when a caller replaces the prefix.
@NotNullByDefault
public final class PNGChunks {
    /// Properties collected from verified chunks.
    public final PNGMetadata info = new PNGMetadata();
    /// Offset of the first IDAT length field.
    private long first;
    /// End of the last complete IDAT chunk.
    private long end;
    /// Current chunk length field, or zero before the signature.
    private long offset;
    /// Bytes already supplied from an incomplete IDAT.
    private int supplied;
    /// Cooperative cancellation signal.
    private final CancellationToken token;
    /// Whether this cursor validates the entire stream (including trailing APNG chunks) in one pass.
    private final boolean fullScan;
    /// Checksum reused for each complete chunk.
    private final CRC32 crc = new CRC32();
    /// Bounded staging buffer for checksums.
    private final byte[] block = new byte[16384];

    /// Starts before the PNG signature for incremental decoding.
    PNGChunks(CancellationToken token) {
        this(token, false);
    }

    /// Starts before the PNG signature with explicit scan mode.
    private PNGChunks(CancellationToken token, boolean fullScan) {
        this.token = token;
        this.fullScan = fullScan;
    }

    /// Validates a complete source without expanding image data.
    public static PNGChunks scan(MemorySegment source, CancellationToken token) {
        var chunks = new PNGChunks(token, true);
        require(chunks.advance(source, null) == FRAME_COMPLETE, "Incomplete PNG stream");
        return chunks;
    }

    /// Decodes the already validated contiguous IDAT range for synchronous reads.
    public void decode(MemorySegment source, PNGRows rows) {
        for (long pos = first; pos < end; ) {
            int length = source.get(INT, pos);
            require(length >= 0 && length <= end - pos - 12, "Changed IDAT length");
            int count = 0;
            while (count < length) {
                count += rows.supply(source, pos + 8 + count, length - count);
                rows.pump();
            }
            pos += 12L + length;
        }
        rows.verifyEnd();
    }

    /// Checks the type code and CRC of a complete chunk.
    private void verify(MemorySegment source, int length) {
        crc.reset();
        long stop = offset + 8 + length;
        for (long pos = offset + 4; pos < stop; ) {
            check(token);
            int n = (int) Math.min(stop - pos, block.length);
            MemorySegment.copy(source, JAVA_BYTE, pos, block, 0, n);
            crc.update(block, 0, n);
            pos += n;
        }
        require((int) crc.getValue() == source.get(INT, stop), "PNG CRC mismatch");
    }

    /// Stops at the first data header, a completed pass, missing input or the validated end.
    DecodeStepKind advance(MemorySegment source, @Nullable PNGRows rows) {
        check(token);
        long size = source.byteSize();
        if (offset == 0) {
            if (size < 8) {
                return NEED_MORE_DATA;
            }
            require(source.get(LONG, 0) == SIGNATURE, "Invalid PNG signature");
            offset = 8;
        }
        if (rows != null && rows.pump()) {
            return PARTIAL_FRAME_READY;
        }
        while (size - offset >= 8) {
            int length = source.get(INT, offset);
            int tag = source.get(INT, offset + 4);
            require(length >= 0, "Invalid PNG chunk length");
            for (int i = 0; i < 4; i++) {
                int letter = (tag >>> (i * 8) & 255) | 32;
                require(letter >= 'a' && letter <= 'z', "Invalid PNG chunk type");
            }
            require((offset == 8) == (tag == IHDR), "Missing or duplicate IHDR");
            long next = offset + 12L + length;
            if (tag == IDAT) {
                if (first == 0) {
                    if (!fullScan) {
                        first = end = offset;
                        return HEADER_READY;
                    }
                    require(size >= next, "Truncated PNG IDAT chunk");
                    first = end = offset;
                    verify(source, length);
                    info.recordIdatForAPNG(offset + 8, length);
                    end = next;
                    supplied = 0;
                    offset = next;
                    continue;
                }
                require(offset == end, "Nonconsecutive IDAT chunks");
                if (rows != null) {
                    int available = (int) Math.min(length, size - offset - 8);
                    while (supplied < available) {
                        supplied += rows.supply(source, offset + 8 + supplied, available - supplied);
                        if (rows.pump()) {
                            return PARTIAL_FRAME_READY;
                        }
                    }
                }
            }
            if (size < next) {
                return NEED_MORE_DATA;
            }
            verify(source, length);
            if (tag == IDAT) {
                info.recordIdatForAPNG(offset + 8, length);
                end = next;
                supplied = 0;
            } else if (tag == IEND) {
                require(first != 0 && length == 0 && next == size, "Invalid PNG end");
                info.verifyAPNGEnd();
                if (rows != null) {
                    rows.verifyEnd();
                }
                return FRAME_COMPLETE;
            } else {
                info.accept(tag, source.asSlice(offset + 8, length), offset + 8, first != 0, token);
            }
            offset = next;
        }
        return NEED_MORE_DATA;
    }
}
