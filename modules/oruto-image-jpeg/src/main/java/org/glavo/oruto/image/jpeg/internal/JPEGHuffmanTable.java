package org.glavo.oruto.image.jpeg.internal;

import org.glavo.oruto.image.CorruptImageException;
import org.jetbrains.annotations.NotNullByDefault;

/// Canonical JPEG Huffman decoding table with strict validation against oversubscribed code sets.
@NotNullByDefault
public final class JPEGHuffmanTable {
    /// Minimum code value per bit length (1..16).
    private final int[] minCode = new int[17];
    /// Maximum code value per bit length (1..16), or -1 if unused.
    private final int[] maxCode = new int[17];
    /// Offset into {@link #values} for each bit length (1..16).
    private final int[] valPtr = new int[17];
    /// Decoded symbol bytes in canonical code order.
    private final int[] values;
    /// Fast 8-bit lookup table packing {@code (length << 8) | symbol} or {@code 0} on miss.
    private final int[] fast = new int[256];

    /// Builds a validated Huffman table from 16 length counts and symbol values.
    public JPEGHuffmanTable(int[] counts, int[] values) {
        if (counts.length != 16) {
            throw new CorruptImageException("Invalid JPEG Huffman counts array");
        }
        int total = 0;
        for (int c : counts) {
            if (c < 0) throw new CorruptImageException("Negative JPEG Huffman count");
            total += c;
        }
        if (total > 256 || total != values.length) {
            throw new CorruptImageException("Invalid JPEG Huffman symbol count");
        }
        this.values = values.clone();

        int code = 0;
        int idx = 0;
        for (int len = 1; len <= 16; len++) {
            int count = counts[len - 1];
            if (count == 0) {
                maxCode[len] = -1;
            } else {
                minCode[len] = code;
                valPtr[len] = idx;
                for (int j = 0; j < count; j++) {
                    if (code >= (1 << len)) {
                        throw new CorruptImageException("Oversubscribed JPEG Huffman table");
                    }
                    int sym = this.values[idx + j];
                    if (len <= 8) {
                        int shift = 8 - len;
                        int start = code << shift;
                        int end = start + (1 << shift);
                        int entry = (len << 8) | (sym & 0xFF);
                        for (int k = start; k < end; k++) {
                            fast[k] = entry;
                        }
                    }
                    code++;
                }
                maxCode[len] = code - 1;
                idx += count;
            }
            code <<= 1;
        }
    }

    /// Decodes the next canonical Huffman symbol from {@code reader}.
    public int decode(JPEGBitReader reader) {
        int peek = reader.peek8();
        if (peek >= 0) {
            int entry = fast[peek];
            if (entry != 0) {
                reader.consume(entry >>> 8);
                return entry & 0xFF;
            }
        }
        int code = 0;
        for (int len = 1; len <= 16; len++) {
            code = (code << 1) | reader.readBit();
            if (code <= maxCode[len]) {
                return values[valPtr[len] + (code - minCode[len])] & 0xFF;
            }
        }
        throw new CorruptImageException("Invalid JPEG Huffman code");
    }
}
