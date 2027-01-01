package org.glavo.oruto.base;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Minimal strict, zero-reflection pure-Java recursive-descent JSON parser shared by platform and tool modules.
@NotNullByDefault
public final class JSONValueParser {
    /// Maximum nested object/array depth defending against nesting bombs.
    public static final int DEFAULT_MAX_DEPTH = 64;

    /// Input JSON text.
    private final String source;
    /// Maximum nesting depth.
    private final int maxDepth;
    /// Whether duplicate object keys are rejected as errors.
    private final boolean rejectDuplicateKeys;
    /// Whether overflowing integer literals fall back to {@link Double#parseDouble(String)}.
    private final boolean doubleFallbackForLargeIntegers;
    /// Next unread UTF-16 code unit.
    private int index;

    private JSONValueParser(String source, int maxDepth, boolean rejectDuplicateKeys,
                            boolean doubleFallbackForLargeIntegers) {
        this.source = Objects.requireNonNull(source, "source");
        this.maxDepth = maxDepth;
        this.rejectDuplicateKeys = rejectDuplicateKeys;
        this.doubleFallbackForLargeIntegers = doubleFallbackForLargeIntegers;
    }

    /// Parses one complete JSON document with configurable duplicate-key and large-integer policies.
    public static @Nullable Object parse(String text, int maxDepth, boolean rejectDuplicateKeys,
                                         boolean doubleFallbackForLargeIntegers) {
        var parser = new JSONValueParser(text, maxDepth, rejectDuplicateKeys, doubleFallbackForLargeIntegers);
        @Nullable Object result = parser.value(0);
        parser.space();
        if (parser.index != text.length()) throw parser.error("Unexpected trailing content");
        return result;
    }

    /// Throws a bounded diagnostic without echoing potentially sensitive input payloads.
    private IllegalArgumentException error(String reason) {
        return new IllegalArgumentException(reason + " at offset " + index);
    }

    /// Advances through RFC 8259 whitespace only.
    private void space() {
        while (index < source.length() && " \r\n\t".indexOf(source.charAt(index)) >= 0) index++;
    }

    /// Consumes {@code expected} when present at the cursor.
    private boolean take(char expected) {
        if (index >= source.length() || source.charAt(index) != expected) return false;
        index++;
        return true;
    }

    /// Consumes one required code unit.
    private char next() {
        if (index >= source.length()) throw error("Unexpected end of JSON");
        return source.charAt(index++);
    }

    /// Parses one JSON string after its opening quote.
    private String string() {
        var out = new StringBuilder();
        while (true) {
            char c = next();
            if (c == '"') return out.toString();
            if (c < 32) throw error("Unescaped control character in JSON string");
            if (c == '\\') {
                char escaped = next();
                out.append(switch (escaped) {
                    case '"', '\\', '/' -> escaped;
                    case 'b' -> '\b';
                    case 'f' -> '\f';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    case 't' -> '\t';
                    case 'u' -> {
                        if (index + 4 > source.length()) throw error("Incomplete unicode escape");
                        int code = 0;
                        for (int i = 0; i < 4; i++) {
                            int digit = Character.digit(next(), 16);
                            if (digit < 0) throw error("Invalid hex digit in unicode escape");
                            code = (code << 4) | digit;
                        }
                        yield (char) code;
                    }
                    default -> throw error("Invalid escape sequence");
                });
            } else {
                out.append(c);
            }
        }
    }

    /// Parses one JSON value honoring {@link #maxDepth}.
    private @Nullable Object value(int depth) {
        if (depth > maxDepth) throw error("JSON nesting depth exceeded");
        space();
        if (index >= source.length()) throw error("Expected JSON value");
        char c = source.charAt(index);
        if (c == '"') {
            index++;
            return string();
        }
        if (c == '{') return object(depth + 1);
        if (c == '[') return array(depth + 1);
        if (source.startsWith("true", index)) {
            index += 4;
            return Boolean.TRUE;
        }
        if (source.startsWith("false", index)) {
            index += 5;
            return Boolean.FALSE;
        }
        if (source.startsWith("null", index)) {
            index += 4;
            return null;
        }
        return number();
    }

    /// Parses one JSON object.
    private Map<String, @Nullable Object> object(int depth) {
        index++; // '{'
        var map = new LinkedHashMap<String, @Nullable Object>();
        space();
        if (take('}')) return map;
        while (true) {
            space();
            if (!take('"')) throw error("Expected object key string");
            String key = string();
            space();
            if (!take(':')) throw error("Expected ':' after object key");
            if (rejectDuplicateKeys && map.containsKey(key)) {
                throw error("Duplicate object key");
            }
            map.put(key, value(depth));
            space();
            if (take('}')) return map;
            if (!take(',')) throw error("Expected ',' or '}' in object");
        }
    }

    /// Parses one JSON array.
    private List<@Nullable Object> array(int depth) {
        index++; // '['
        var list = new ArrayList<@Nullable Object>();
        space();
        if (take(']')) return list;
        while (true) {
            list.add(value(depth));
            space();
            if (take(']')) return list;
            if (!take(',')) throw error("Expected ',' or ']' in array");
        }
    }

    /// Parses an RFC 8259 number into {@link Long} (when exact) or finite {@link Double}.
    private Number number() {
        int start = index;
        take('-');
        if (index >= source.length()) throw error("Invalid JSON number");
        char first = next();
        if (first == '0') {
            if (index < source.length() && Character.isDigit(source.charAt(index))) {
                throw error("Leading zero in JSON number");
            }
        } else if (first >= '1' && first <= '9') {
            while (index < source.length() && Character.isDigit(source.charAt(index))) index++;
        } else {
            throw error("Invalid JSON number");
        }
        boolean floating = false;
        if (take('.')) {
            floating = true;
            if (index >= source.length() || !Character.isDigit(source.charAt(index))) {
                throw error("Expected fractional digit");
            }
            while (index < source.length() && Character.isDigit(source.charAt(index))) index++;
        }
        if (take('e') || take('E')) {
            floating = true;
            if (!take('+')) take('-');
            if (index >= source.length() || !Character.isDigit(source.charAt(index))) {
                throw error("Expected exponent digit");
            }
            while (index < source.length() && Character.isDigit(source.charAt(index))) index++;
        }
        String raw = source.substring(start, index);
        if (!floating) {
            try {
                return Long.parseLong(raw);
            } catch (NumberFormatException overflow) {
                if (!doubleFallbackForLargeIntegers) throw error("Integer literal overflow");
            }
        }
        double parsed = Double.parseDouble(raw);
        if (!Double.isFinite(parsed)) throw error("Non-finite JSON number");
        return parsed;
    }
}
