package org.glavo.oruto.shader.emit;

import java.nio.ByteBuffer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.nio.ByteOrder.LITTLE_ENDIAN;

/// Direct3D container checksum. The first twenty bytes are excluded.
@NotNullByDefault
final class DXBCChecksum {
    /// Per-round MD5 rotations.
    private static final int @Unmodifiable [] SHIFTS = {7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21};
    /// MD5 sine table.
    private static final int @Unmodifiable [] CONSTANTS = constants();

    /// Computes the standard round constants once, identically on every host.
    private static int[] constants() {
        int[] result = new int[64];
        for (int i = 0; i < 64; i++) result[i] = (int) (long) (0x1p32 * Math.abs(StrictMath.sin(i + 1)));
        return result;
    }

    /// Initial digest words.
    private final int[] state = {0x67452301, 0xefcdab89, 0x98badcfe, 0x10325476};

    /// Returns the sixteen bytes in container order.
    static byte[] compute(byte @Unmodifiable [] bytes) {
        var checksum = new DXBCChecksum();
        var input = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN).position(20);
        int bits = input.remaining() << 3;
        while (input.remaining() >= 64) {
            checksum.block(input);
            input.position(input.position() + 64);
        }
        // DXBC puts the length before the short tail and a second marker at the end.
        var last = ByteBuffer.allocate(64).order(LITTLE_ENDIAN);
        if (input.remaining() >= 56) {
            checksum.block(last.put(input).put((byte) 0x80).rewind());
            last = ByteBuffer.allocate(64).order(LITTLE_ENDIAN);
            last.putInt(bits);
        } else {
            last.putInt(bits).put(input).put((byte) 0x80);
        }
        checksum.block(last.putInt(60, (bits >>> 2) | 1).rewind());
        var digest = ByteBuffer.allocate(16).order(LITTLE_ENDIAN);
        digest.asIntBuffer().put(checksum.state);
        return digest.array();
    }

    /// Incorporates one little-endian block without advancing the buffer.
    private void block(ByteBuffer data) {
        int a = state[0], b = state[1], c = state[2], d = state[3];
        for (int i = 0; i < 64; i++) {
            int f, index;
            if (i < 16) {
                f = (b & c) | (~b & d);
                index = i;
            } else if (i < 32) {
                f = (d & b) | (~d & c);
                index = (5 * i + 1) & 15;
            } else if (i < 48) {
                f = b ^ c ^ d;
                index = (3 * i + 5) & 15;
            } else {
                f = c ^ (b | ~d);
                index = (7 * i) & 15;
            }
            int sum = a + f + CONSTANTS[i] + data.getInt(data.position() + index * 4);
            a = d;
            d = c;
            c = b;
            b += Integer.rotateLeft(sum, SHIFTS[(i >>> 4) * 4 + (i & 3)]);
        }
        state[0] += a;
        state[1] += b;
        state[2] += c;
        state[3] += d;
    }
}
