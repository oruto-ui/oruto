package org.glavo.oruto.shader.emit;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.nio.ByteOrder.LITTLE_ENDIAN;

/// Aligned, little-endian SM 5.0 chunks without their headers.
@NotNullByDefault
record DXBCContainer(ByteBuffer inputs, ByteBuffer outputs, ByteBuffer program) {
    /// Container and chunk identifiers in little-endian order.
    private static final int MAGIC = 0x43425844, ISGN = 0x4e475349, OSGN = 0x4e47534f, SHEX = 0x58454853;

    /// Serializes the three required chunks in a stable order.
    byte[] encode() {
        int size = 44 + 24 + inputs.remaining() + outputs.remaining() + program.remaining();
        var data = ByteBuffer.allocate(size).order(LITTLE_ENDIAN);
        data.putInt(MAGIC).position(20).putInt(1).putInt(size).putInt(3).position(44);
        chunk(data, 32, ISGN, inputs);
        chunk(data, 36, OSGN, outputs);
        chunk(data, 40, SHEX, program);
        data.put(4, DXBCChecksum.compute(data.array()));
        return data.array();
    }

    /// Writes a chunk and records its absolute offset.
    private static void chunk(ByteBuffer data, int slot, int tag, ByteBuffer payload) {
        data.putInt(slot, data.position()).putInt(tag).putInt(payload.remaining()).put(payload.duplicate());
    }

    /// Validates the entire directory, including any unrecognized chunks.
    static DXBCContainer decode(byte @Unmodifiable [] bytes) {
        var data = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN);
        int size = bytes.length;
        require(size >= 44 && size % 4 == 0 && data.getInt(0) == MAGIC
                && data.getInt(20) == 1 && data.getInt(24) == size, "Invalid DXBC header");
        int count = data.getInt(28);
        require(count >= 3 && count <= (size - 32) / 12, "Invalid DXBC directory");
        int[] offsets = new int[count];
        data.position(32).asIntBuffer().get(offsets);
        Arrays.sort(offsets);
        int end = 32 + count * 4;
        Map<Integer, ByteBuffer> chunks = new HashMap<>();
        for (int offset : offsets) {
            require(offset >= end && offset % 4 == 0 && offset <= size - 8, "Invalid DXBC chunk offset");
            int length = data.getInt(offset + 4);
            require(length >= 0 && length % 4 == 0 && length <= size - offset - 8, "Invalid DXBC chunk size");
            end = offset + 8 + length;
            var chunk = data.slice(offset + 8, length).order(LITTLE_ENDIAN);
            require(chunks.put(data.getInt(offset), chunk) == null, "Duplicate DXBC chunk");
        }
        require(chunks.containsKey(ISGN) && chunks.containsKey(OSGN) && chunks.containsKey(SHEX),
                "Missing DXBC chunk");
        require(Arrays.equals(bytes, 4, 20, DXBCChecksum.compute(bytes), 0, 16), "Invalid DXBC checksum");
        return new DXBCContainer(chunks.get(ISGN), chunks.get(OSGN), chunks.get(SHEX));
    }

    /// Reports a malformed binary without exposing buffer exceptions.
    static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
