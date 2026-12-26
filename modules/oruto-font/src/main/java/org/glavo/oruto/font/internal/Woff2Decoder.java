package org.glavo.oruto.font.internal;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.font.internal.Bytes.*;

import org.glavo.oruto.font.*;
import java.lang.foreign.MemorySegment;
import java.nio.*;
import java.util.*;
import static org.glavo.oruto.font.TableTag.*;

/// Reconstructs shared tables once, including when a collection reuses a glyph pair.
@NotNullByDefault
public final class Woff2Decoder {
    private static final ByteBuffer EMPTY = ByteBuffer.allocate(0).asReadOnlyBuffer();
    private static final String TAGS = "cmapheadhheahmtxmaxpnameOS/2postcvt fpgmglyflocaprepCFF VORGEBDT"
            + "EBLCgasphdmxkernLTSHPCLTVDMXvheavmtxBASEGDEFGPOSGSUBEBSCJSTFMATHCBDTCBLCCOLRCPALSVG "
            + "sbixacntavarbdatblocbslncvarfdscfeatfmtxfvargvarhstyjustlcarmortmorxopbdproptrakZapfSilfGlatGlocFeatSill";

    @NotNullByDefault
    private static final class Table {
        /// Directory tag, declared SFNT size and length within the Brotli output.
        final int tag, size, length;
        final boolean transformed;
        ByteBuffer input = EMPTY;
        byte @Nullable [] result;
        @Nullable Table pair;
        int @Nullable [] positions;
        int locationFormat;

        Table(ByteBuffer b) {
            int flags = octet(b), i = (flags & 63) * 4, version = flags >> 6;
            tag = i == 252 ? b.getInt() : TableTag.of(TAGS.substring(i, i + 4)).value();
            size = base128(b);
            boolean glyphs = tag == GLYF.value() || tag == LOCA.value();
            transformed = version != (glyphs ? 3 : 0);
            require(!transformed || (glyphs ? version == 0 : tag == HMTX.value() && version == 1));
            length = transformed ? base128(b) : size;
            if (transformed && tag == LOCA.value()) require(length == 0);
        }

        byte[] bytes() {
            require(result != null);
            return Objects.requireNonNull(result);
        }
    }

    @NotNullByDefault
    private record Directory(int flavor, Map<Integer, Table> tables) {
        Table get(TableTag tag) {
            var table = tables.get(tag.value());
            require(table != null);
            return Objects.requireNonNull(table);
        }

        int field(TableTag tag, int offset) {
            return Short.toUnsignedInt(ByteBuffer.wrap(get(tag).bytes()).getShort(offset));
        }

        Sfnt.Face reconstruct(int budget) {
            if (tables.containsKey(GLYF.value()) || tables.containsKey(LOCA.value())) {
                var g = get(GLYF);
                var l = get(LOCA);
                require(g.transformed == l.transformed && (g.pair == null || g.pair == l)
                        && (l.pair == null || l.pair == g));
                g.pair = l;
                l.pair = g;
                int count = field(MAXP, 4), format = field(HEAD, 50);
                if (g.transformed && g.result == null) {
                    var glyphs = new Woff2Glyphs(g.input, count, format, budget);
                    require(l.size == glyphs.loca.length);
                    l.result = glyphs.loca;
                    g.result = glyphs.glyf;
                }
                var glyphs = ByteBuffer.wrap(g.bytes());
                if (g.positions == null) {
                    g.positions = GlyphData.validate(glyphs, ByteBuffer.wrap(l.bytes()), format, count);
                    g.locationFormat = format;
                }
                int[] positions = Objects.requireNonNull(g.positions);
                require(positions.length == count + 1 && g.locationFormat == format);
                if (tables.containsKey(HMTX.value()) && get(HMTX).result == null) {
                    var h = get(HMTX);
                    int metrics = field(HHEA, 34);
                    require(metrics > 0 && metrics <= count && h.size == 2 * (count + metrics));
                    int flags = octet(h.input);
                    require(flags > 0 && flags <= 3);
                    var output = ByteBuffer.allocate(h.size);
                    for (int i = 0; i < metrics; i++) output.putShort(i * 4, h.input.getShort());
                    for (int i = 0; i < count; i++) {
                        short bearing = (flags & (i < metrics ? 1 : 2)) == 0 ? h.input.getShort()
                                : positions[i] == positions[i + 1] ? 0 : glyphs.getShort(positions[i] + 2);
                        output.putShort(i < metrics ? i * 4 + 2 : 2 * (metrics + i), bearing);
                    }
                    require(!h.input.hasRemaining());
                    h.result = output.array();
                }
            }
            var result = new LinkedHashMap<Integer, byte[]>();
            tables.forEach((tag, table) -> result.put(tag, table.bytes()));
            return new Sfnt.Face(flavor, result);
        }
    }

    private Woff2Decoder() {}

    static ByteBuffer take(ByteBuffer source, int length) {
        require(length >= 0 && length <= source.remaining());
        var result = source.slice(source.position(), length);
        source.position(source.position() + length);
        return result;
    }

    static int octet(ByteBuffer b) { return Byte.toUnsignedInt(b.get()); }
    static int ushort(ByteBuffer b) { return Short.toUnsignedInt(b.getShort()); }

    /// Decodes a 255UInt16 with all three extended forms.
    static int uint255(ByteBuffer b) {
        int code = octet(b);
        return switch (code) {
            case 253 -> ushort(b);
            case 254 -> 506 + octet(b);
            case 255 -> 253 + octet(b);
            default -> code;
        };
    }

    /// Rejects overlong and oversized web-font lengths before allocation.
    private static int base128(ByteBuffer b) {
        int n = 0;
        for (int i = 0; i < 5; i++) {
            int next = octet(b);
            require((i != 0 || next != 128) && n <= Sfnt.LIMIT >> 7);
            n = (n << 7) | (next & 127);
            if (next < 128) return n;
        }
        throw new CorruptFontException("Overlong UIntBase128");
    }

    /// Expands one stream and returns a standalone SFNT or a shared-table TTC.
    public static MemorySegment decode(MemorySegment source) {
        try {
            return read(source);
        } catch (BufferUnderflowException | BufferOverflowException | IndexOutOfBoundsException ex) {
            throw new CorruptFontException("Invalid WOFF2 table bounds");
        }
    }

    private static MemorySegment read(MemorySegment source) {
        require(word(source, 0) == 0x774f4632);
        int length = word(source, 8), count = u16(source, 12), size = word(source, 16);
        require(length >= 48 && length <= source.byteSize() && count > 0 && count <= 4096
                && size > 0 && size <= Sfnt.LIMIT && u16(source, 14) == 0);
        var b = source.asSlice(0, length).asByteBuffer().position(48);
        int total = 0, original = 0;
        var tables = new Table[count];
        for (int i = 0; i < count; i++) {
            var table = new Table(b);
            tables[i] = table;
            total += table.length;
            original += Sfnt.padded(table.size);
            require(total <= Sfnt.LIMIT && original <= Sfnt.LIMIT);
        }
        int flavor = word(source, 4);
        boolean collection = flavor == 0x74746366;
        int version = collection ? b.getInt() : 0;
        require(!collection || version == 0x10000 || version == 0x20000);
        int faces = collection ? uint255(b) : 1;
        require(faces > 0);
        var directories = new ArrayList<Directory>();
        int refs = 0;
        for (int i = 0; i < faces; i++) {
            int n = collection ? uint255(b) : count;
            refs += n;
            require(n > 0 && n <= count && refs <= Sfnt.LIMIT / 128);
            var dir = new Directory(collection ? b.getInt() : flavor, new LinkedHashMap<>());
            for (int j = 0; j < n; j++) {
                var table = tables[collection ? index(uint255(b), count) : j];
                require(dir.tables.put(table.tag, table) == null);
            }
            directories.add(dir);
        }
        int compressed = word(source, 20);
        require(compressed > 0 && compressed <= Sfnt.LIMIT && compressed <= b.remaining());
        Sfnt.validateTrailer(source, 28, (long)b.position() + compressed, length);
        byte[] input = new byte[compressed];
        b.get(input);
        var payload = ByteBuffer.wrap(BrotliDecoder.decode(input, total));
        for (var t : tables) {
            t.input = take(payload, t.length);
            if (!t.transformed) {
                t.result = new byte[t.length];
                t.input.get(t.result);
            }
        }
        var output = new ArrayList<Sfnt.Face>();
        int budget = Sfnt.LIMIT;
        var seen = Collections.newSetFromMap(new IdentityHashMap<byte[], Boolean>());
        for (var dir : directories) {
            var face = dir.reconstruct(budget);
            for (var table : face.tables().values()) {
                if (seen.add(table)) budget -= Sfnt.padded(table.length);
                require(budget >= 0);
            }
            output.add(face);
        }
        return MemorySegment.ofArray(Sfnt.write(version, output));
    }
}
