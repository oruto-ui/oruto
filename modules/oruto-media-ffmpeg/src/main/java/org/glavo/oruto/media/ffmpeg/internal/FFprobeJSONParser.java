package org.glavo.oruto.media.ffmpeg.internal;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.glavo.oruto.media.MediaTrackKind;
import org.glavo.oruto.media.pipeline.MediaColorInfo;
import org.glavo.oruto.media.pipeline.MediaInfo;
import org.glavo.oruto.media.pipeline.MediaPipelineException;
import org.glavo.oruto.media.pipeline.MediaStreamInfo;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Minimal, strict, zero-reflection pure-Java JSON parser converting {@code ffprobe -print_format json} into {@link MediaInfo}.
@NotNullByDefault
public final class FFprobeJSONParser {
    /// Maximum accepted JSON payload size (16 MiB).
    public static final int MAX_BYTES = 16 * 1024 * 1024;
    /// Maximum nested object/array depth defending against nesting bombs.
    public static final int MAX_DEPTH = 64;

    /// Input JSON text.
    private final String input;
    /// Current character index.
    private int pos;

    private FFprobeJSONParser(String input) {
        this.input = input;
    }

    /// Parses UTF-8 {@code ffprobe} JSON output into an immutable {@link MediaInfo}.
    public static MediaInfo parse(byte[] utf8Json) throws MediaPipelineException {
        if (utf8Json.length > MAX_BYTES) {
            throw new MediaPipelineException("ffprobe JSON output exceeds " + MAX_BYTES + " bytes");
        }
        return parse(new String(utf8Json, StandardCharsets.UTF_8));
    }

    /// Parses {@code ffprobe} JSON text into an immutable {@link MediaInfo}.
    public static MediaInfo parse(String json) throws MediaPipelineException {
        if (json.length() > MAX_BYTES) {
            throw new MediaPipelineException("ffprobe JSON output exceeds " + MAX_BYTES + " chars");
        }
        var parser = new FFprobeJSONParser(json);
        Object root = parser.parseValue(0);
        parser.skipWhitespace();
        if (parser.pos != parser.input.length()) {
            throw parser.error("Unexpected trailing content");
        }
        if (!(root instanceof Map<?, ?> rawRoot)) {
            throw new MediaPipelineException("Expected root JSON object from ffprobe");
        }
        @SuppressWarnings("unchecked")
        Map<String, @Nullable Object> rootObj = (Map<String, @Nullable Object>) rawRoot;
        return toMediaInfo(rootObj);
    }

    /// Converts the parsed JSON object map into {@link MediaInfo}.
    @SuppressWarnings("unchecked")
    private static MediaInfo toMediaInfo(Map<String, @Nullable Object> root) throws MediaPipelineException {
        @Nullable Map<String, @Nullable Object> format = root.get("format") instanceof Map<?, ?> m
                ? (Map<String, @Nullable Object>) m : null;
        String container = format != null ? stringOrDefault(format.get("format_name"), "") : "";
        Duration duration = format != null ? parseDurationSeconds(format.get("duration")) : Duration.ZERO;
        long sizeBytes = format != null ? parseLong(format.get("size"), 0L) : 0L;
        long overallBitrate = format != null ? parseLong(format.get("bit_rate"), 0L) : 0L;
        var metadata = new LinkedHashMap<String, String>();
        if (format != null && format.get("tags") instanceof Map<?, ?> tags) {
            for (var entry : tags.entrySet()) {
                if (entry.getKey() instanceof String k && entry.getValue() != null) {
                    metadata.put(k, String.valueOf(entry.getValue()));
                }
            }
        }
        var streams = new ArrayList<MediaStreamInfo>();
        if (root.get("streams") instanceof List<?> rawStreams) {
            for (Object item : rawStreams) {
                if (!(item instanceof Map<?, ?> rawStream)) continue;
                @Nullable var stream = toStreamInfo((Map<String, @Nullable Object>) rawStream);
                if (stream != null) streams.add(stream);
            }
        }
        if (duration.isZero()) {
            for (var stream : streams) {
                if (stream.bitrateBps() > 0 && sizeBytes > 0 && duration.isZero()) {
                    break;
                }
            }
        }
        return new MediaInfo(container, duration, sizeBytes, overallBitrate, streams, metadata);
    }

    /// Converts one JSON stream object into {@link MediaStreamInfo}, ignoring unsupported stream kinds (e.g. data).
    @SuppressWarnings("unchecked")
    private static @Nullable MediaStreamInfo toStreamInfo(Map<String, @Nullable Object> obj) {
        String codecType = stringOrDefault(obj.get("codec_type"), "").toLowerCase(Locale.ROOT);
        MediaTrackKind kind = switch (codecType) {
            case "video" -> MediaTrackKind.VIDEO;
            case "audio" -> MediaTrackKind.AUDIO;
            case "subtitle" -> MediaTrackKind.SUBTITLE;
            default -> null;
        };
        if (kind == null) return null;

        int index = (int) parseLong(obj.get("index"), 0L);
        String codecName = stringOrDefault(obj.get("codec_name"), "unknown");
        @Nullable String codecLongName = nullableString(obj.get("codec_long_name"));
        long bitrate = parseLong(obj.get("bit_rate"), 0L);
        int width = (int) parseLong(obj.get("width"), 0L);
        int height = (int) parseLong(obj.get("height"), 0L);
        double fps = parseRational(nullableString(obj.get("avg_frame_rate")));
        if (fps <= 0d) {
            fps = parseRational(nullableString(obj.get("r_frame_rate")));
        }
        @Nullable String pixFmt = nullableString(obj.get("pix_fmt"));
        @Nullable MediaColorInfo colorInfo = kind == MediaTrackKind.VIDEO ? parseColorInfo(obj) : null;
        int sampleRate = (int) parseLong(obj.get("sample_rate"), 0L);
        int channels = (int) parseLong(obj.get("channels"), 0L);
        @Nullable String channelLayout = nullableString(obj.get("channel_layout"));

        boolean isDefault = false;
        boolean attachedPicture = false;
        if (obj.get("disposition") instanceof Map<?, ?> disp) {
            isDefault = parseLong(disp.get("default"), 0L) != 0L;
            attachedPicture = parseLong(disp.get("attached_pic"), 0L) != 0L;
        }
        @Nullable String language = null;
        @Nullable String title = null;
        if (obj.get("tags") instanceof Map<?, ?> tags) {
            language = nullableString(tags.get("language"));
            title = nullableString(tags.get("title"));
        }
        return new MediaStreamInfo(index, kind, codecName, codecLongName, language, title, bitrate,
                width, height, fps, pixFmt, colorInfo, sampleRate, channels, channelLayout,
                isDefault, attachedPicture);
    }

    /// Extracts colorimetry and HDR classification for a video stream.
    private static @Nullable MediaColorInfo parseColorInfo(Map<String, @Nullable Object> obj) {
        @Nullable String primaries = nullableString(obj.get("color_primaries"));
        @Nullable String transfer = nullableString(obj.get("color_transfer"));
        @Nullable String matrix = nullableString(obj.get("color_space"));
        @Nullable String range = nullableString(obj.get("color_range"));
        if (primaries == null && transfer == null && matrix == null && range == null) {
            return null;
        }
        boolean fullRange = "pc".equalsIgnoreCase(range) || "jpeg".equalsIgnoreCase(range);
        boolean hdr = "smpte2084".equalsIgnoreCase(transfer)
                || "arib-std-b67".equalsIgnoreCase(transfer)
                || "bt2020".equalsIgnoreCase(primaries);
        return new MediaColorInfo(primaries, transfer, matrix, fullRange, hdr);
    }

    /// Parses a rational frame-rate string such as `"30000/1001"`.
    static double parseRational(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return 0d;
        int slash = raw.indexOf('/');
        if (slash < 0) {
            try {
                double val = Double.parseDouble(raw.trim());
                return Double.isFinite(val) && val > 0d ? val : 0d;
            } catch (NumberFormatException ignored) {
                return 0d;
            }
        }
        try {
            double num = Double.parseDouble(raw.substring(0, slash).trim());
            double den = Double.parseDouble(raw.substring(slash + 1).trim());
            if (den <= 0d || !Double.isFinite(num) || !Double.isFinite(den)) return 0d;
            double result = num / den;
            return Double.isFinite(result) && result > 0d ? result : 0d;
        } catch (NumberFormatException ignored) {
            return 0d;
        }
    }

    /// Parses a decimal duration in seconds into a {@link Duration}.
    private static Duration parseDurationSeconds(@Nullable Object raw) {
        if (raw == null) return Duration.ZERO;
        String text = String.valueOf(raw).trim();
        if (text.isEmpty() || "N/A".equalsIgnoreCase(text)) return Duration.ZERO;
        try {
            double seconds = Double.parseDouble(text);
            if (!Double.isFinite(seconds) || seconds <= 0d) return Duration.ZERO;
            long nanos = Math.round(seconds * 1_000_000_000d);
            return Duration.ofNanos(nanos);
        } catch (NumberFormatException ignored) {
            return Duration.ZERO;
        }
    }

    /// Parses a JSON number or numeric string as a long, falling back on {@code defaultValue}.
    private static long parseLong(@Nullable Object raw, long defaultValue) {
        if (raw == null) return defaultValue;
        if (raw instanceof Number n) return n.longValue();
        String text = String.valueOf(raw).trim();
        if (text.isEmpty() || "N/A".equalsIgnoreCase(text)) return defaultValue;
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException ignored) {
            try {
                return (long) Double.parseDouble(text);
            } catch (NumberFormatException ignored2) {
                return defaultValue;
            }
        }
    }

    /// Returns a non-null string representation or {@code fallback}.
    private static String stringOrDefault(@Nullable Object raw, String fallback) {
        return raw == null ? fallback : String.valueOf(raw);
    }

    /// Returns a non-blank string or {@code null}.
    private static @Nullable String nullableString(@Nullable Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw);
        return s.isEmpty() ? null : s;
    }

    private @Nullable Object parseValue(int depth) throws MediaPipelineException {
        if (depth > MAX_DEPTH) {
            throw error("JSON nesting exceeds maximum depth " + MAX_DEPTH);
        }
        skipWhitespace();
        if (pos >= input.length()) throw error("Unexpected end of JSON");
        char ch = input.charAt(pos);
        return switch (ch) {
            case '{' -> parseObject(depth + 1);
            case '[' -> parseArray(depth + 1);
            case '"' -> parseString();
            case 't' -> parseLiteral("true", Boolean.TRUE);
            case 'f' -> parseLiteral("false", Boolean.FALSE);
            case 'n' -> parseLiteral("null", null);
            default -> {
                if (ch == '-' || (ch >= '0' && ch <= '9')) yield parseNumber();
                throw error("Unexpected character '" + ch + "'");
            }
        };
    }

    private Map<String, @Nullable Object> parseObject(int depth) throws MediaPipelineException {
        if (depth > MAX_DEPTH) {
            throw error("JSON nesting exceeds maximum depth " + MAX_DEPTH);
        }
        pos++; // '{'
        var map = new LinkedHashMap<String, @Nullable Object>();
        skipWhitespace();
        if (peek('}')) {
            pos++;
            return map;
        }
        while (true) {
            skipWhitespace();
            if (!peek('"')) throw error("Expected object key string");
            String key = parseString();
            skipWhitespace();
            expect(':');
            @Nullable Object value = parseValue(depth);
            map.put(key, value);
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return map;
            }
            expect(',');
        }
    }

    private List<@Nullable Object> parseArray(int depth) throws MediaPipelineException {
        if (depth > MAX_DEPTH) {
            throw error("JSON nesting exceeds maximum depth " + MAX_DEPTH);
        }
        pos++; // '['
        var list = new ArrayList<@Nullable Object>();
        skipWhitespace();
        if (peek(']')) {
            pos++;
            return list;
        }
        while (true) {
            list.add(parseValue(depth));
            skipWhitespace();
            if (peek(']')) {
                pos++;
                return list;
            }
            expect(',');
        }
    }

    private String parseString() throws MediaPipelineException {
        expect('"');
        var sb = new StringBuilder();
        while (pos < input.length()) {
            char ch = input.charAt(pos++);
            if (ch == '"') return sb.toString();
            if (ch == '\\') {
                if (pos >= input.length()) throw error("Unterminated escape sequence");
                char esc = input.charAt(pos++);
                switch (esc) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (pos + 4 > input.length()) throw error("Incomplete unicode escape");
                        String hex = input.substring(pos, pos + 4);
                        pos += 4;
                        try {
                            sb.append((char) Integer.parseInt(hex, 16));
                        } catch (NumberFormatException ex) {
                            throw error("Invalid unicode escape \\u" + hex);
                        }
                    }
                    default -> throw error("Invalid escape \\" + esc);
                }
            } else if (ch < 0x20) {
                throw error("Unescaped control character in string");
            } else {
                sb.append(ch);
            }
        }
        throw error("Unterminated JSON string");
    }

    private Number parseNumber() throws MediaPipelineException {
        int start = pos;
        if (peek('-')) pos++;
        if (pos >= input.length()) throw error("Incomplete JSON number");
        char first = input.charAt(pos++);
        if (first == '0') {
            // Leading zero allowed alone.
        } else if (first >= '1' && first <= '9') {
            while (pos < input.length() && isDigit(input.charAt(pos))) pos++;
        } else {
            throw error("Invalid JSON number");
        }
        boolean isFloat = false;
        if (peek('.')) {
            isFloat = true;
            pos++;
            if (pos >= input.length() || !isDigit(input.charAt(pos))) throw error("Invalid fractional number");
            while (pos < input.length() && isDigit(input.charAt(pos))) pos++;
        }
        if (peek('e') || peek('E')) {
            isFloat = true;
            pos++;
            if (peek('+') || peek('-')) pos++;
            if (pos >= input.length() || !isDigit(input.charAt(pos))) throw error("Invalid exponent");
            while (pos < input.length() && isDigit(input.charAt(pos))) pos++;
        }
        String token = input.substring(start, pos);
        try {
            if (!isFloat) {
                try {
                    return Long.parseLong(token);
                } catch (NumberFormatException ignored) {
                    return Double.parseDouble(token);
                }
            }
            return Double.parseDouble(token);
        } catch (NumberFormatException ex) {
            throw error("Unparseable JSON number " + token);
        }
    }

    private @Nullable Object parseLiteral(String literal, @Nullable Object value) throws MediaPipelineException {
        if (!input.startsWith(literal, pos)) {
            throw error("Expected literal " + literal);
        }
        pos += literal.length();
        return value;
    }

    private void skipWhitespace() {
        while (pos < input.length()) {
            char ch = input.charAt(pos);
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') pos++;
            else break;
        }
    }

    private boolean peek(char expected) {
        return pos < input.length() && input.charAt(pos) == expected;
    }

    private void expect(char expected) throws MediaPipelineException {
        if (!peek(expected)) throw error("Expected '" + expected + "'");
        pos++;
    }

    private static boolean isDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }

    private MediaPipelineException error(String message) {
        return new MediaPipelineException(message + " at offset " + pos);
    }
}
