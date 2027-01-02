package org.glavo.oruto.image.hdr.internal;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.image.CorruptImageException;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Buffered sequential reader over a borrowed read-only {@link MemorySegment}.
@NotNullByDefault
public final class HDRReader {
    /// Staging buffer size for bulk copies from heap or off-heap segments.
    private static final int BUFFER_SIZE = 8192;

    /// Underlying encoded data.
    private final MemorySegment source;
    /// Staged input bytes.
    private final byte[] buffer = new byte[BUFFER_SIZE];
    /// Next source offset to stage.
    private long nextFillOffset;
    /// Number of valid bytes in {@link #buffer}.
    private int limit;
    /// Current read cursor inside {@link #buffer}.
    private int cursor;

    /// Creates a reader positioned at byte offset zero.
    public HDRReader(MemorySegment source) {
        this(source, 0L);
    }

    /// Creates a reader positioned at {@code startOffset}.
    public HDRReader(MemorySegment source, long startOffset) {
        this.source = source;
        this.nextFillOffset = startOffset;
    }

    /// Returns the exact logical byte offset of the next unread byte.
    public long position() {
        return nextFillOffset - (limit - cursor);
    }

    /// Refills the staging buffer or throws {@link CorruptImageException} at EOF.
    private void refill() {
        long remaining = source.byteSize() - nextFillOffset;
        if (remaining <= 0) {
            throw new CorruptImageException("Unexpected end of Radiance HDR stream");
        }
        int count = (int) Math.min(BUFFER_SIZE, remaining);
        MemorySegment.copy(source, JAVA_BYTE, nextFillOffset, buffer, 0, count);
        nextFillOffset += count;
        cursor = 0;
        limit = count;
    }

    /// Reads one unsigned byte in {@code 0..255}.
    public int readByte() {
        if (cursor == limit) {
            refill();
        }
        return buffer[cursor++] & 0xFF;
    }

    /// Reads exactly {@code length} bytes into {@code destination} starting at {@code offset}.
    public void readBytes(byte[] destination, int offset, int length) {
        int remaining = length;
        int destOffset = offset;
        while (remaining > 0) {
            if (cursor == limit) {
                refill();
            }
            int available = Math.min(limit - cursor, remaining);
            System.arraycopy(buffer, cursor, destination, destOffset, available);
            cursor += available;
            destOffset += available;
            remaining -= available;
        }
    }

    /// Reads one ASCII line terminated by {@code \n}, stripping an optional preceding {@code \r}.
    /// Rejects lines exceeding {@code maxBytes} or streams ending before {@code \n}.
    public String readHeaderLine(int maxBytes) {
        var line = new StringBuilder();
        int read = 0;
        while (true) {
            if (read >= maxBytes) {
                throw new CorruptImageException("Radiance HDR header exceeds maximum size");
            }
            int b;
            try {
                b = readByte();
            } catch (CorruptImageException failure) {
                var error = new CorruptImageException("Truncated Radiance HDR header");
                error.initCause(failure);
                throw error;
            }
            read++;
            if (b == '\n') {
                int len = line.length();
                if (len > 0 && line.charAt(len - 1) == '\r') {
                    line.setLength(len - 1);
                }
                return line.toString();
            }
            line.append((char) b);
        }
    }
}
