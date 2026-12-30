package org.glavo.oruto.image.jpeg.internal;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.glavo.oruto.image.CorruptImageException;
import org.jetbrains.annotations.NotNullByDefault;

/// Byte-stuffed JPEG entropy bit reader handling {@code FF 00} stuffing and restart markers.
@NotNullByDefault
public final class JPEGBitReader {
    /// Backing read-only JPEG byte segment.
    private final MemorySegment data;
    /// Current byte offset inside {@link #data}.
    private long pos;
    /// End offset of {@link #data}.
    private final long end;
    /// Bit buffer holding MSB-aligned unread bits.
    private int bitBuf;
    /// Number of valid bits currently buffered in {@link #bitBuf}.
    private int bitCount;
    /// Whether an unexpected marker or EOF was hit.
    private boolean hitMarker;

    /// Starts reading entropy-coded bits at {@code startOffset}.
    public JPEGBitReader(MemorySegment data, long startOffset) {
        this.data = data;
        this.pos = startOffset;
        this.end = data.byteSize();
    }

    /// Current byte offset in the source segment.
    public long position() {
        return pos;
    }

    /// Ensures at least {@code needed} bits are available in {@link #bitBuf} (padding with 1s at EOI/marker).
    private void fill(int needed) {
        while (bitCount < needed) {
            if (hitMarker || pos >= end) {
                bitBuf = (bitBuf << 8) | 0xFF;
                bitCount += 8;
                continue;
            }
            int b = data.get(ValueLayout.JAVA_BYTE, pos++) & 0xFF;
            if (b == 0xFF) {
                if (pos >= end) {
                    hitMarker = true;
                    bitBuf = (bitBuf << 8) | 0xFF;
                    bitCount += 8;
                    continue;
                }
                int next = data.get(ValueLayout.JAVA_BYTE, pos) & 0xFF;
                if (next == 0x00) {
                    pos++; // Stuffed literal 0xFF byte.
                } else {
                    // Encountered a real marker (e.g. RSTn or EOI); leave pos pointing at 0xFF.
                    pos--;
                    hitMarker = true;
                    bitBuf = (bitBuf << 8) | 0xFF;
                    bitCount += 8;
                    continue;
                }
            }
            bitBuf = (bitBuf << 8) | b;
            bitCount += 8;
        }
    }

    /// Peeks the next 8 bits MSB-aligned without consuming, or -1 if a marker was hit prematurely.
    public int peek8() {
        if (bitCount < 8 && !hitMarker) {
            fill(8);
        }
        if (bitCount < 8) return -1;
        return (bitBuf >>> (bitCount - 8)) & 0xFF;
    }

    /// Consumes {@code count} previously peeked bits.
    public void consume(int count) {
        bitCount -= count;
    }

    /// Reads one bit (0 or 1).
    public int readBit() {
        if (bitCount == 0) fill(1);
        return (bitBuf >>> --bitCount) & 1;
    }

    /// Reads {@code count} bits (0..16) unsigned.
    public int readBits(int count) {
        if (count == 0) return 0;
        if (bitCount < count) fill(count);
        bitCount -= count;
        return (bitBuf >>> bitCount) & ((1 << count) - 1);
    }

    /// Decodes a signed JPEG magnitude-extended integer (ITU-T T.81 Table F.2).
    public int receiveExtend(int size) {
        if (size == 0) return 0;
        int val = readBits(size);
        int threshold = 1 << (size - 1);
        return val < threshold ? val - ((1 << size) - 1) : val;
    }

    /// Aligns to the next byte boundary and consumes the expected restart marker {@code RST0..RST7}.
    public void consumeRestart(int expectedRstIndex) {
        bitBuf = 0;
        bitCount = 0;
        hitMarker = false;
        while (pos < end) {
            int b = data.get(ValueLayout.JAVA_BYTE, pos) & 0xFF;
            if (b == 0xFF) {
                while (pos < end && (data.get(ValueLayout.JAVA_BYTE, pos) & 0xFF) == 0xFF) {
                    pos++;
                }
                if (pos >= end) throw new CorruptImageException("Truncated JPEG restart marker");
                int marker = data.get(ValueLayout.JAVA_BYTE, pos++) & 0xFF;
                if (marker == JPEGConstants.RST0 + (expectedRstIndex & 7)) {
                    return;
                }
                if (marker == JPEGConstants.EOI) {
                    pos -= 2;
                    return;
                }
                throw new CorruptImageException("Unexpected JPEG marker at restart boundary: 0xFF"
                        + Integer.toHexString(marker));
            }
            pos++;
        }
    }

    /// Advances past any trailing fill bits / stuffing to position at the next marker byte after {@code 0xFF}.
    public long alignToNextMarker() {
        bitBuf = 0;
        bitCount = 0;
        if (hitMarker && pos < end && (data.get(ValueLayout.JAVA_BYTE, pos) & 0xFF) == 0xFF) {
            return pos;
        }
        hitMarker = false;
        while (pos < end) {
            if ((data.get(ValueLayout.JAVA_BYTE, pos) & 0xFF) == 0xFF) {
                if (pos + 1 < end && (data.get(ValueLayout.JAVA_BYTE, pos + 1) & 0xFF) == 0x00) {
                    pos += 2;
                    continue;
                }
                return pos;
            }
            pos++;
        }
        return end;
    }
}
