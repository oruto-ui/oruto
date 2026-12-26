package org.glavo.oruto.font.internal;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.font.internal.Bytes.*;

import org.glavo.oruto.font.CorruptFontException;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import static org.glavo.oruto.font.TableTag.*;
import java.util.*;
import java.util.zip.*;

/// Validates the complete WOFF directory before expanding any table.
@NotNullByDefault
public final class Woff1Decoder {
    private Woff1Decoder() {}

    /// Returns a standalone SFNT, rejecting overlapping payloads and inconsistent sizes.
    public static MemorySegment decode(MemorySegment data) {
        require(word(data, 0) == 0x774f4646);
        int count = u16(data, 12), directory = 44 + 20 * count;
        long length = u32(data, 8), size = u32(data, 16);
        require(count > 0 && count <= 4096 && u16(data, 14) == 0 && size <= Sfnt.LIMIT);
        require(length >= directory && length <= data.byteSize());
        long total = 12L + 16 * count;
        var spans = new TreeMap<Long, Long>();
        for (int p = 44; p < directory; p += 20) {
            long start = u32(data, p + 4), compressed = u32(data, p + 8);
            int original = word(data, p + 12);
            require(start >= directory && start % 4 == 0 && compressed <= original && start + compressed <= length);
            if (compressed != 0) require(spans.put(start, start + compressed) == null);
            total += Sfnt.padded(original);
        }
        require(total == size);
        long previous = directory;
        for (var span : spans.entrySet()) {
            require(previous <= span.getKey());
            previous = span.getValue();
        }
        Sfnt.validateTrailer(data, 24, previous, length);
        var tables = new LinkedHashMap<Integer, byte[]>();
        try (var inflater = new Inflater()) {
            for (int p = 44; p < directory; p += 20) {
                int compressed = word(data, p + 8);
                byte[] table = new byte[word(data, p + 12)];
                var input = data.asSlice(u32(data, p + 4), compressed);
                if (compressed == table.length) MemorySegment.ofArray(table).copyFrom(input);
                else {
                    inflater.reset();
                    inflater.setInput(input.asByteBuffer());
                    int off = 0;
                    while (off < table.length && !inflater.finished()) {
                        int n = inflater.inflate(table, off, table.length - off);
                        if (n == 0) break;
                        off += n;
                    }
                    // Consume the trailing Adler-32 checksum when the exact output fill did not finish in the same call.
                    if (off == table.length && !inflater.finished()) {
                        byte[] probe = new byte[1];
                        require(inflater.inflate(probe) == 0 && inflater.finished());
                    }
                    require(off == table.length && inflater.finished() && inflater.getRemaining() == 0);
                }
                require(tables.put(word(data, p), table) == null);
            }
        } catch (DataFormatException ex) {
            throw new CorruptFontException("Invalid WOFF zlib stream");
        }
        if (tables.containsKey(GLYF.value())) {
            require(tables.containsKey(LOCA.value()) && tables.containsKey(HEAD.value()) && tables.containsKey(MAXP.value()));
            int format = u16(MemorySegment.ofArray(tables.get(HEAD.value())), 50);
            int glyphs = u16(MemorySegment.ofArray(tables.get(MAXP.value())), 4);
            GlyphData.validate(ByteBuffer.wrap(tables.get(GLYF.value())), ByteBuffer.wrap(tables.get(LOCA.value())),
                    format, glyphs);
        }
        return MemorySegment.ofArray(Sfnt.write(0, List.of(new Sfnt.Face(word(data, 4), tables))));
    }
}
