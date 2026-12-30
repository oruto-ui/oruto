package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Wire values and rejection of ambiguous documents.
@NotNullByDefault
final class JSONCodecTest {
    /// UTF-16, controls, nested collections, nulls and 64-bit identifiers survive a round trip.
    @Test void roundTrip() {
        var value = JSONCodec.parse("{\"a\":[true,false,null,-0.25e2,9223372036854775807]}");
        assertEquals(value, JSONCodec.parse(JSONCodec.stringify(value)));
        assertEquals(Long.MAX_VALUE, ((List<?>) ((Map<?, ?>) value).get("a")).getLast());
        var text = "\"\\/\t\r\n\b\f\u0001\u4f60\u597d\ud83d\ude42";
        assertEquals(text, JSONCodec.parse(JSONCodec.stringify(text)));
        assertEquals(text, JSONCodec.parse("\"\\\"\\\\\\/\\t\\r\\n\\b\\f\\u0001\\u4f60\\u597d\\ud83d\\ude42\""));
    }

    /// Malformed messages fail before reaching the host.
    @Test void malformed() {
        for (var text : List.of("", "true x", "[]]", "1.", "[0,]", "-01", "2e+", "1e999", "\"\\u00xx\"",
                "{\"a\":1,\"a\":2}", "\"\\q\"", "\"\n\"", "[".repeat(1000))) {
            assertThrows(IllegalArgumentException.class, () -> JSONCodec.parse(text), text);
        }
        assertThrows(IllegalArgumentException.class, () -> JSONCodec.stringify(Double.NaN));
    }
}
