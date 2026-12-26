package org.glavo.oruto.font.internal;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.font.internal.Bytes.*;

import java.nio.ByteBuffer;
import java.util.*;

/// Canonical SFNT directories with identity-shared TTC table storage.
@NotNullByDefault
public final class Sfnt {
    /// Maximum aggregate size of a web-font payload or rebuilt file.
    public static final int LIMIT = 128 << 20;
    private static final int HEAD = 0x68656164;

    private Sfnt() {}

    /// Table payloads are borrowed until writing completes.
    @NotNullByDefault
    public record Face(int flavor, Map<Integer, byte[]> tables) {}

    /// Optional metadata and private data may not alias table payloads or exceed the declared file.
    static void validateTrailer(java.lang.foreign.MemorySegment data, int p, long end, long length) {
        long metadata = u32(data, p), compressed = u32(data, p + 4), original = u32(data, p + 8);
        if (metadata == 0) require(compressed == 0 && original == 0);
        else {
            require(metadata % 4 == 0 && metadata >= end && compressed > 0 && original > 0);
            end = metadata + compressed;
            require(end <= length);
        }
        long offset = u32(data, p + 12), size = u32(data, p + 16);
        if (offset == 0) require(size == 0);
        else require(offset % 4 == 0 && offset >= end && size > 0 && offset + size <= length);
    }

    static int padded(int size) {
        require(size >= 0 && size <= LIMIT);
        return (size + 3) & ~3;
    }

    private static int checksum(ByteBuffer data, int offset, int length) {
        int sum = 0;
        for (int i = 0; i < length; i += 4) sum += data.getInt(offset + i);
        return sum;
    }

    /// A zero collection version requests a standalone face.
    public static byte[] write(int version, List<Face> faces) {
        int header = version == 0 ? 0 : 12 + 4 * faces.size() + (version == 0x20000 ? 12 : 0);
        int start = header;
        for (var face : faces) {
            int n = face.tables.size();
            require(n > 0 && n <= 4096);
            start += 12 + 16 * n;
            require(start <= LIMIT);
        }
        int end = start;
        var offsets = new IdentityHashMap<byte[], Integer>();
        for (var face : faces) {
            for (byte[] table : face.tables.values()) {
                if (offsets.putIfAbsent(table, end) == null) end += padded(table.length);
                require(end <= LIMIT);
            }
        }
        var data = ByteBuffer.allocate(end);
        if (version != 0) data.putInt(0x74746366).putInt(version).putInt(faces.size());
        data.position(header);
        var sums = new IdentityHashMap<byte[], Integer>();
        int adjustment = -1;
        for (int i = 0; i < faces.size(); i++) {
            if (version != 0) data.putInt(12 + 4 * i, data.position());
            var face = faces.get(i);
            int n = face.tables.size(), power = Integer.highestOneBit(n);
            data.putInt(face.flavor).putShort((short)n).putShort((short)(power * 16))
                    .putShort((short)Integer.numberOfTrailingZeros(power)).putShort((short)((n - power) * 16));
            var tags = new ArrayList<>(face.tables.keySet());
            tags.sort(Integer::compareUnsigned);
            for (int tag : tags) {
                byte[] table = face.tables.get(tag);
                int offset = offsets.get(table);
                if (!sums.containsKey(table)) {
                    data.put(offset, table);
                    if (tag == HEAD) {
                        require(table.length >= 12);
                        adjustment = offset + 8;
                        data.putInt(adjustment, 0);
                    }
                    sums.put(table, checksum(data, offset, table.length));
                }
                data.putInt(tag).putInt(sums.get(table)).putInt(offset).putInt(table.length);
            }
        }
        if (version == 0 && adjustment >= 0) data.putInt(adjustment, 0xb1b0afba - checksum(data, 0, end));
        return data.array();
    }
}
