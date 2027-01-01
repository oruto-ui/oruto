package org.glavo.oruto.platform.web.internal.protocol;

import java.util.List;
import java.util.Map;
import org.glavo.oruto.base.JSONValueParser;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Strict JSON for bounded browser messages. Integers use signed long precision.
@NotNullByDefault
public final class JSONCodec {
    /// Static codec only.
    private JSONCodec() {}

    /// Parses one complete JSON document, rejecting duplicate keys and overflowing integers.
    public static @Nullable Object parse(String text) {
        return JSONValueParser.parse(text, JSONValueParser.DEFAULT_MAX_DEPTH, true, false);
    }

    /// Encodes string-keyed maps, lists, strings, finite numbers, booleans and null.
    public static String stringify(@Nullable Object value) {
        var out = new StringBuilder();
        write(out, value, 0);
        return out.toString();
    }

    /// Bounds recursion even for accidental cyclic input.
    private static void write(StringBuilder out, @Nullable Object value, int depth) {
        if (depth > JSONValueParser.DEFAULT_MAX_DEPTH) throw new IllegalArgumentException("JSON depth limit");
        switch (value) {
            case null -> out.append("null");
            case String s -> quote(out, s);
            case Boolean b -> out.append(b);
            case Number n -> {
                if (!Double.isFinite(n.doubleValue())) throw new IllegalArgumentException("Invalid JSON number");
                out.append(n);
            }
            case Map<?, ?> map -> {
                out.append('{');
                boolean comma = false;
                for (var entry : map.entrySet()) {
                    if (!(entry.getKey() instanceof String key)) throw new IllegalArgumentException("Non-string key");
                    if (comma) out.append(',');
                    quote(out, key);
                    out.append(':');
                    write(out, entry.getValue(), depth + 1);
                    comma = true;
                }
                out.append('}');
            }
            case List<?> list -> {
                out.append('[');
                boolean comma = false;
                for (@Nullable Object item : list) {
                    if (comma) out.append(',');
                    write(out, item, depth + 1);
                    comma = true;
                }
                out.append(']');
            }
            default -> throw new IllegalArgumentException("Unsupported JSON type");
        }
    }

    /// Escapes lone surrogates as well as paired UTF-16 units.
    private static void quote(StringBuilder out, String s) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32 || Character.isSurrogate(c)) {
                out.append("\\u");
                for (int shift = 12; shift >= 0; shift -= 4) out.append(Character.forDigit((c >> shift) & 15, 16));
            } else out.append(c);
        }
        out.append('"');
    }
}
