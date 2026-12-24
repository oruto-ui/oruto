package cloud.oruto.font.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.font.CorruptFontException;
import cloud.oruto.font.internal.BrotliDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/// Independent RFC 7932 encoder vectors including dictionary words and a window wrap.
@NotNullByDefault
final class BrotliStreamTest {
    private static void check(String encoded, String expected) {
        byte[] input = Base64.getDecoder().decode(encoded);
        var bytes = expected.getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(bytes, BrotliDecoder.decode(input, bytes.length));
        assertThrows(CorruptFontException.class, () -> BrotliDecoder.decode(input, bytes.length - 1));
        assertThrows(CorruptFontException.class, () -> BrotliDecoder.decode(input, bytes.length + 1));
        assertThrows(CorruptFontException.class, () ->
                BrotliDecoder.decode(Arrays.copyOf(input, input.length - 1), bytes.length));
    }

    @Test void dictionaryAndTransforms() {
        check("GwoA+CUAApioIA==", "information");
        check("GwoA+CUAApgQJQ==", "Information");
        check("GxMA+CUAApioab0B", " the information of ");
        check("GwwA+CUAIphIIQ==", "international");
        check("Gw4A+KXY8kqSYCKFCQ==", "internationally");
        check("GwoA+CUAApgYIQ==", "development");
        check("Gw4A+CUAQpiIIw==", "development of ");
        check("GxcAaCQAcpBCgqkUa4G+GA==", "https://www.example.com/");
        check("GxMA+KXS9GqSYIqBFE4=", "internationalization");
        check("GxIA+KXS9EqSYIqBFE4=", "internationalizatio");
        check("GwwA+CUAIphg5QE=", "International");
        check("GxIA+CUAQpjwiBoB", " the International ");
        check("GxkAaCQAapBhgnME", "the beginning of the world");
        check("GwoA+CUAApiwIA==", "application");
        check("Gw8A+CUASpBgaoRkYgA=", "application/json");
    }

    @Test void storedAndMultiBlock() {
        check("CwSAcmF3IGJ5dGVzAw==", "raw bytes");
        check("Iew8ACDgkCM9UOIRpEELNuDAIY408QnotrbvlPvMdrgEpCg2oD8bAAjUAHEkAUACIA4LQEABAA==",
                "International application development. ".repeat(220));
    }

    /// Each single-command stream references dictionary word zero of length ten.
    /// Expected bytes were independently decoded with the reference Brotli implementation.
    @Test void allDictionaryTransforms() throws Exception {
        var data = java.nio.ByteBuffer.wrap(Woff2AndBrotliDecoderTest.fixture("transforms.bin"));
        for (int transform = 0; transform < 121; transform++) {
            byte[] encoded = new byte[Byte.toUnsignedInt(data.get())];
            byte[] expected = new byte[Byte.toUnsignedInt(data.get())];
            data.get(encoded).get(expected);
            assertArrayEquals(expected, BrotliDecoder.decode(encoded, expected.length), "Transform " + transform);
        }
        assertFalse(data.hasRemaining());
    }

    /// An aligned metadata block carries one ignored byte before a final empty block.
    @Test void metadata() {
        assertArrayEquals(new byte[0], BrotliDecoder.decode(new byte[]{0x2c,0,65,3}, 0));
    }
}
