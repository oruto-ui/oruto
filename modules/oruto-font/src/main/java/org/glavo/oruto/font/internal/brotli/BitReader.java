/* Copyright 2015 Google Inc. All Rights Reserved.

      Distributed under MIT license.
      See org/glavo/oruto/font/BROTLI-LICENSE.txt.
*/

package org.glavo.oruto.font.internal.brotli;

import org.jetbrains.annotations.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/// Prefix lookup allows zero-padded lookahead. Every consumed bit must be present.
@NotNullByDefault
final class BitReader {
    private final ByteBuffer input;
    private int offset;
    private int bit;

    BitReader(byte[] data) {
        input = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
    }

    int peek() {
        int left = input.limit() - offset;
        if (left >= 4) return input.getInt(offset) >>> bit;
        int value = 0;
        for (int i = left - 1; i >= 0; i--) value = (value << 8) | (input.get(offset + i) & 255);
        return value >>> bit;
    }

    void advance(int count) {
        bit += count;
        offset += bit >>> 3;
        bit &= 7;
        if (offset > input.limit() || (offset == input.limit() && bit != 0))
            throw new BrotliRuntimeException("Truncated bits");
    }

    static int readBits(BitReader br, int n) {
        if (n == 0) return 0;
        int value = br.peek() & ((1 << n) - 1);
        br.advance(n);
        return value;
    }

    void align() {
        if (bit != 0 && readBits(this, 8 - bit) != 0) throw new BrotliRuntimeException("Invalid padding");
    }

    void skip(int count) {
        if (count > input.limit() - offset) throw new BrotliRuntimeException("Truncated block");
        offset += count;
    }

    void copy(byte[] output, int pos, int count) {
        skip(count);
        input.get(offset - count, output, pos, count);
    }

    boolean finished() { return offset == input.limit(); }
}
