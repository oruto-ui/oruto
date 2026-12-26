package org.glavo.oruto.webview.system.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.webview.WebResourceResponse;
import java.util.*;

/// Shared document-start bridge with a two-string JSON wire format.
@NotNullByDefault
public final class WebViewBridgeScripts {
    /// Edge transport.
    public static final String WEBVIEW2_SHIM = shim("window.chrome.webview") + """
            if (window === window.top) window.chrome.webview.addEventListener('message', event => {
                const message = JSON.parse(event.data);
                window.__orutoDispatch(message.channel, message.payload);
            });
            """;
    /// Cocoa transport.
    public static final String WKWEBVIEW_SHIM = shim("window.webkit.messageHandlers.oruto");
    /// ES5 bridge for WebKit releases predating arrow functions and shorthand properties.
    public static final String LEGACY_WKWEBVIEW_SHIM = """
            (function () {
                if (window !== window.top) return;
                window.oruto = {postMessage: function (channel, payload) {
                    window.webkit.messageHandlers.oruto.postMessage(JSON.stringify({channel:String(channel), payload:String(payload)}));
                }};
                window.__orutoDispatch = function (channel, payload) {
                    var event = document.createEvent('CustomEvent');
                    event.initCustomEvent('oruto:message', false, false, {channel:channel, payload:payload});
                    return window.dispatchEvent(event);
                };
            })();
            """;
    /// GTK uses WebKit's message handler convention.
    public static final String WEBKITGTK_SHIM = WKWEBVIEW_SHIM;

    /// No instances.
    private WebViewBridgeScripts() {}

    /// Installs only in the main document.
    private static String shim(String target) {
        return """
                (() => {
                    if (window !== window.top) return;
                    window.oruto = {postMessage(channel, payload) {
                        %s.postMessage(JSON.stringify({channel:String(channel), payload:String(payload)}));
                    }};
                    window.__orutoDispatch = (channel, payload) =>
                        window.dispatchEvent(new CustomEvent('oruto:message', {detail:{channel, payload}}));
                })();
                """.formatted(target);
    }

    /// Quotes JSON and JavaScript literals including inline script delimiters.
    public static String escapeJsString(String text) {
        var out = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32 || c == '<' || c == 0x2028 || c == 0x2029 || Character.isSurrogate(c))
                out.append("\\u").append(HexFormat.of().toHexDigits(c));
            else out.append(c);
        }
        return out.append('"').toString();
    }

    /// Encodes a single message.
    public static String encodeMessage(String channel, String payload) {
        return "{\"channel\":" + escapeJsString(channel) + ",\"payload\":" + escapeJsString(payload) + "}";
    }

    /// Invokes the document bridge with data-only arguments.
    static String dispatch(String channel, String payload) {
        return "window.__orutoDispatch(" + escapeJsString(channel) + "," + escapeJsString(payload) + ")";
    }

    /// Decoded application message.
    @NotNullByDefault
    public record Message(String channel, String payload) {}

    /// Rejects malformed, duplicate or trailing fields.
    public static Message decodeMessage(String json) {
        var parser = new Parser(json);
        parser.expect('{');
        var fields = new HashMap<String,String>();
        for (int i = 0; i < 2; i++) {
            if (i != 0) parser.expect(',');
            String name = parser.string();
            parser.expect(':');
            fields.put(name, parser.string());
        }
        parser.expect('}');
        if (!json.substring(parser.index).isBlank() || !fields.keySet().equals(Set.of("channel", "payload")))
            throw new IllegalArgumentException("Invalid message fields");
        return new Message(fields.get("channel"), fields.get("payload"));
    }

    /// Bounded flat JSON reader.
    @NotNullByDefault
    private static final class Parser {
        /// Source text.
        private final String text;
        /// Next character.
        private int index;
        /// Starts at the opening brace.
        Parser(String text) { this.text = text; }
        /// Rejects truncated escapes.
        char next() {
            if (index >= text.length()) throw new IllegalArgumentException("Truncated message");
            return text.charAt(index++);
        }
        /// Consumes a structural character.
        void expect(char c) {
            char value;
            do { value = next(); } while (" \n\r\t".indexOf(value) >= 0);
            if (value != c) throw new IllegalArgumentException("Invalid message");
        }
        /// Reads one quoted string.
        String string() {
            expect('"');
            var out = new StringBuilder();
            for (char c = next(); c != '"'; c = next()) {
                if (c < 32) throw new IllegalArgumentException("Control character");
                if (c == '\\') {
                    char escape = next();
                    if (escape == 'u') {
                        int code = 0;
                        for (int i = 0; i < 4; i++) code = code * 16 + HexFormat.fromHexDigit(next());
                        c = (char) code;
                    } else {
                        int pos = "\"\\/bfnrt".indexOf(escape);
                        if (pos < 0) throw new IllegalArgumentException("Invalid escape");
                        c = "\"\\/\b\f\n\r\t".charAt(pos);
                    }
                }
                out.append(c);
            }
            return out.toString();
        }
    }

    /// Single validated response header.
    public static String headers(WebResourceResponse response) {
        if (response.mimeType().chars().anyMatch(c -> c < 32 || c == 127))
            throw new IllegalArgumentException("Invalid MIME type");
        return "Content-Type: " + response.mimeType() + "\r\n";
    }
}
