package cloud.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.webview.WebResourceResponse;
import static cloud.oruto.webview.system.internal.WebViewBridgeScripts.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Browser-independent message codec and headers.
@NotNullByDefault
class WebViewBridgeScriptsTest {
    /// Preserves control characters and non-BMP payloads.
    @Test void messages() {
        var payload = "a\"\\\n\r\t\u2028</script>\ud83c\udf0d";
        var encoded = encodeMessage("x", payload);
        assertFalse(encoded.contains("</script>"));
        assertEquals(new Message("x", payload), decodeMessage(encoded));
        assertEquals(new Message("id", "\n"), decodeMessage("{\"payload\":\"\\n\",\"channel\":\"id\"}"));
        assertThrows(IllegalArgumentException.class, () -> decodeMessage(encoded + "x"));
        assertThrows(IllegalArgumentException.class, () -> decodeMessage("{}"));
        assertEquals("Content-Type: text/html\r\n", headers(WebResourceResponse.html("ok")));
        assertThrows(IllegalArgumentException.class, () -> headers(new WebResourceResponse(200, "text/html\nX: 1", new byte[0])));
    }
}
