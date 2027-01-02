package org.glavo.oruto.image.gif.internal;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;

/// Fast primitive open-addressed hash-table LZW compressor for GIF image data.
/// Emits variable-width LSB-first codes (3..12 bits) packed into 255-byte GIF sub-blocks.
@NotNullByDefault
public final class GIFLZWEncoder {
    /// Maximum GIF LZW dictionary size (12-bit codes).
    private static final int MAX_CODES = 4096;
    /// Power-of-two hash table size keeping load factor <= 0.5 at max dictionary fill.
    private static final int HASH_SIZE = 8192;
    /// Hash mask for {@link #HASH_SIZE}.
    private static final int HASH_MASK = HASH_SIZE - 1;
    /// Maximum payload bytes per GIF data sub-block.
    private static final int MAX_SUB_BLOCK = 255;

    /// Hash table keys encoding {@code (prefix << 8) | pixel}, or {@code -1} when empty.
    private final int[] hashKeys = new int[HASH_SIZE];
    /// Hash table dictionary codes paired with {@link #hashKeys}.
    private final short[] hashCodes = new short[HASH_SIZE];
    /// Reusable sub-block byte buffer.
    private final byte[] subBlock = new byte[MAX_SUB_BLOCK];
    /// Number of bytes buffered in {@link #subBlock}.
    private int subBlockLength;
    /// LSB-first bit accumulator.
    private int bitBuffer;
    /// Valid bits currently held in {@link #bitBuffer}.
    private int bitCount;

    /// Creates a reusable LZW encoder.
    public GIFLZWEncoder() {}

    /// Computes the valid GIF LZW minimum code size (2..8) for a palette of {@code paletteSize} entries.
    public static int minCodeSizeForPalette(int paletteSize) {
        int bits = 2;
        while ((1 << bits) < paletteSize && bits < 8) {
            bits++;
        }
        return bits;
    }

    /// Encodes {@code indices} using {@code minCodeSize} (2..8) and writes the code-size byte,
    /// sub-block chain, and terminating {@code 0x00} byte to {@code output}.
    public void encode(byte[] indices, int minCodeSize, OutputStream output) throws IOException {
        if (minCodeSize < 2 || minCodeSize > 8) {
            throw new IllegalArgumentException("Invalid GIF LZW minimum code size: " + minCodeSize);
        }
        output.write(minCodeSize);
        subBlockLength = 0;
        bitBuffer = 0;
        bitCount = 0;

        int clearCode = 1 << minCodeSize;
        int eoiCode = clearCode + 1;
        int codeSize = minCodeSize + 1;
        int maxCode = 1 << codeSize;
        int nextCode = eoiCode + 1;

        Arrays.fill(hashKeys, -1);
        emit(clearCode, codeSize, output);

        if (indices.length > 0) {
            int current = indices[0] & 0xFF;
            for (int i = 1; i < indices.length; i++) {
                int next = indices[i] & 0xFF;
                int key = (current << 8) | next;
                int slot = hashSlot(key);
                if (hashKeys[slot] == key) {
                    current = hashCodes[slot] & 0xFFFF;
                    continue;
                }
                emit(current, codeSize, output);
                if (nextCode < MAX_CODES) {
                    hashKeys[slot] = key;
                    hashCodes[slot] = (short) nextCode;
                    nextCode++;
                    // The decoder lags by one entry, so widen before emitting the code after entry maxCode is queued.
                    if (nextCode > maxCode && codeSize < 12) {
                        codeSize++;
                        maxCode = 1 << codeSize;
                    }
                } else {
                    emit(clearCode, codeSize, output);
                    Arrays.fill(hashKeys, -1);
                    codeSize = minCodeSize + 1;
                    maxCode = 1 << codeSize;
                    nextCode = eoiCode + 1;
                }
                current = next;
            }
            emit(current, codeSize, output);
            // If nextCode equals maxCode, reading the final code pushes the decoder over the width boundary.
            if (nextCode == maxCode && codeSize < 12) {
                codeSize++;
            }
        }

        emit(eoiCode, codeSize, output);
        flushBits(output);
        flushSubBlock(output);
        output.write(0);
    }

    /// Probes the open-addressed hash table for {@code key}, returning its slot or the first empty slot.
    private int hashSlot(int key) {
        int slot = ((key * 0x9E3779B1) >>> 19) & HASH_MASK;
        while (true) {
            int existing = hashKeys[slot];
            if (existing == key || existing == -1) {
                return slot;
            }
            slot = (slot + 1) & HASH_MASK;
        }
    }

    /// Writes {@code codeSize} LSB-first bits of {@code code} into the bit stream.
    private void emit(int code, int codeSize, OutputStream output) throws IOException {
        bitBuffer |= (code << bitCount);
        bitCount += codeSize;
        while (bitCount >= 8) {
            subBlock[subBlockLength++] = (byte) bitBuffer;
            bitBuffer >>>= 8;
            bitCount -= 8;
            if (subBlockLength == MAX_SUB_BLOCK) {
                flushSubBlock(output);
            }
        }
    }

    /// Flushes any partial trailing byte remaining in {@link #bitBuffer}.
    private void flushBits(OutputStream output) throws IOException {
        if (bitCount > 0) {
            subBlock[subBlockLength++] = (byte) bitBuffer;
            bitBuffer = 0;
            bitCount = 0;
        }
    }

    /// Emits buffered sub-block bytes preceded by their length byte.
    private void flushSubBlock(OutputStream output) throws IOException {
        if (subBlockLength > 0) {
            output.write(subBlockLength);
            output.write(subBlock, 0, subBlockLength);
            subBlockLength = 0;
        }
    }
}
