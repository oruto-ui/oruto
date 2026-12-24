package cloud.oruto.font.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.font.*;
import cloud.oruto.font.internal.Woff1Decoder;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.*;
import static cloud.oruto.font.TableTag.*;
import static cloud.oruto.font.tests.TestFontBuilder.*;

import java.util.zip.Deflater;
import static cloud.oruto.font.tests.Woff2AndBrotliDecoderTest.compare;

/// Independent table compression with mixed stored and deflated records.
@NotNullByDefault
final class Woff1DecoderTest {
    static byte[] pack(TestFontBuilder font) {
        int count = font.tables.size();
        var output = ByteBuffer.allocate(65536).putInt(0x774f4646).putInt(font.version)
                .putShort(12, (short)count).putInt(16, (int)font.build().byteSize());
        int offset = 44 + count * 20;
        output.position(44);
        try (var zip = new Deflater()) {
            for (var entry : font.tables.entrySet()) {
                byte[] bytes = entry.getValue();
                var compressed = new byte[bytes.length + 32];
                zip.reset();
                zip.setInput(bytes);
                zip.finish();
                int n = zip.deflate(compressed);
                int size = Math.min(n, bytes.length);
                output.putInt(TableTag.of(entry.getKey()).value()).putInt(offset).putInt(size)
                        .putInt(bytes.length).putInt(0);
                output.put(offset, size == n ? compressed : bytes, 0, size);
                offset += (size + 3) & ~3;
            }
        }
        return Arrays.copyOf(output.putInt(8, offset).array(), offset);
    }

    @Test void roundTrip() {
        for (var font : List.of(new TestFontBuilder(), FontSubsetterTest.compact())) {
            var encoded = MemorySegment.ofArray(pack(font));
            Woff2AndBrotliDecoderTest.verifyChecksums(Woff1Decoder.decode(encoded));
            compare(FontFace.parse(font.build()), FontFace.parse(encoded));
        }
    }

    @Test void malformed() {
        var good = pack(new TestFontBuilder());
        for (int field : new int[]{8, 12, 16, 24, 36, 48, 52, 56}) {
            var bad = ByteBuffer.wrap(good.clone()).putInt(field, Integer.MAX_VALUE);
            assertThrows(CorruptFontException.class, () -> FontFace.parse(MemorySegment.ofArray(bad.array())));
        }
        good[ByteBuffer.wrap(good).getInt(48)] ^= 1;
        assertThrows(CorruptFontException.class, () -> FontFace.parse(MemorySegment.ofArray(good)));
    }
}
