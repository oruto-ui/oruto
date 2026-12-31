package org.glavo.oruto.example.benchmark;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Structured benchmark report with zero-reflection JSON serialization/parsing, Markdown formatting,
/// and baseline regression diffing.
@NotNullByDefault
public record BenchmarkReport(
        EnvironmentInfo environment,
        @Unmodifiable List<SceneResult> scenes,
        double weightedFps
) {
    /// Host, JVM, backend, and viewport metadata recorded alongside benchmark results.
    @NotNullByDefault
    public record EnvironmentInfo(
            String javaVersion,
            String osName,
            String osArch,
            String platformId,
            String backendId,
            String adapterName,
            int viewportWidth,
            int viewportHeight,
            float scaleFactor,
            String pacingMode,
            int warmupFrames,
            int measureFrames,
            String timestampIso
    ) {}

    /// Measured metrics and invariant status for one benchmark scene.
    @NotNullByDefault
    public record SceneResult(
            String id,
            String title,
            String category,
            float weight,
            int presentedFrames,
            int commitCount,
            double wallDurationMs,
            double avgFrameMs,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            double fps,
            double jank60Percent,
            double jank120Percent,
            double avgCommitMs,
            double p95CommitMs,
            double avgPresentMs,
            double acquireWaitMs,
            double rasterMs,
            double submitMs,
            double dirtyTilePercent,
            double avgDamageRects,
            long avgSyncedBytes,
            boolean expectZeroSteadyCommits,
            boolean idleAudit,
            boolean passed,
            @Nullable String error
    ) {}

    /// Comparison outcome against a baseline report entry.
    @NotNullByDefault
    public enum DiffStatus {
        /// Performance improved beyond threshold.
        IMPROVED,
        /// Within acceptable regression threshold.
        OK,
        /// Slower than baseline beyond threshold.
        REGRESSION,
        /// Scene was absent from the baseline report.
        NEW
    }

    /// Per-scene delta against a baseline run.
    @NotNullByDefault
    public record SceneDiff(
            String id,
            double baselineFps,
            double currentFps,
            double deltaFpsPercent,
            double baselineP95Ms,
            double currentP95Ms,
            double deltaP95Percent,
            DiffStatus status
    ) {}

    /// Validates and computes weighted FPS if needed.
    public BenchmarkReport {
        Objects.requireNonNull(environment, "environment");
        scenes = List.copyOf(Objects.requireNonNull(scenes, "scenes"));
    }

    /// Builds a report computing weighted aggregate FPS across non-idle scenes.
    public static BenchmarkReport create(EnvironmentInfo environment, List<SceneResult> scenes) {
        double weightSum = 0.0;
        double weightedFpsSum = 0.0;
        for (var s : scenes) {
            if (!s.idleAudit() && s.weight() > 0f && s.fps() > 0.0) {
                weightSum += s.weight();
                weightedFpsSum += s.weight() * s.fps();
            }
        }
        double aggregate = weightSum > 0.0 ? weightedFpsSum / weightSum : 0.0;
        return new BenchmarkReport(environment, scenes, aggregate);
    }

    /// Returns whether every scene satisfied its execution and invariant checks.
    public boolean allPassed() {
        for (var s : scenes) {
            if (!s.passed()) return false;
        }
        return true;
    }

    /// Compares this report against {@code baseline} using {@code thresholdPercent}.
    public @Unmodifiable List<SceneDiff> diffAgainst(BenchmarkReport baseline, double thresholdPercent) {
        var byId = new LinkedHashMap<String, SceneResult>();
        for (var s : baseline.scenes()) byId.put(s.id(), s);
        var diffs = new ArrayList<SceneDiff>(scenes.size());
        for (var cur : scenes) {
            @Nullable var prev = byId.get(cur.id());
            if (prev == null || cur.idleAudit()) {
                diffs.add(new SceneDiff(cur.id(), 0.0, cur.fps(), 0.0, 0.0, cur.p95Ms(), 0.0,
                        prev == null ? DiffStatus.NEW : DiffStatus.OK));
                continue;
            }
            double deltaFps = prev.fps() > 0.0 ? 100.0 * (cur.fps() - prev.fps()) / prev.fps() : 0.0;
            double deltaP95 = prev.p95Ms() > 0.0 ? 100.0 * (cur.p95Ms() - prev.p95Ms()) / prev.p95Ms() : 0.0;
            DiffStatus status;
            if (deltaFps < -thresholdPercent || deltaP95 > thresholdPercent) {
                status = DiffStatus.REGRESSION;
            } else if (deltaFps > thresholdPercent || deltaP95 < -thresholdPercent) {
                status = DiffStatus.IMPROVED;
            } else {
                status = DiffStatus.OK;
            }
            diffs.add(new SceneDiff(cur.id(), prev.fps(), cur.fps(), deltaFps,
                    prev.p95Ms(), cur.p95Ms(), deltaP95, status));
        }
        return List.copyOf(diffs);
    }

    /// Renders a human-readable Markdown scorecard with optional baseline diff table.
    public String toMarkdown(@Nullable List<SceneDiff> diffs) {
        var sb = new StringBuilder(2048);
        sb.append("# Oruto End-to-End Render Benchmark Report\n\n");
        sb.append("- **Weighted FPS**: `").append(fmt1(weightedFps)).append("`\n");
        sb.append("- **Platform / Backend**: `").append(environment.platformId())
                .append("` / `").append(environment.backendId()).append("` (")
                .append(environment.adapterName()).append(")\n");
        sb.append("- **Viewport**: `").append(environment.viewportWidth()).append('x')
                .append(environment.viewportHeight()).append("` @ `")
                .append(fmt2(environment.scaleFactor())).append("x` · pacing=`")
                .append(environment.pacingMode()).append("` · warmup=`")
                .append(environment.warmupFrames()).append("` · measure=`")
                .append(environment.measureFrames()).append("`\n");
        sb.append("- **Runtime**: Java `").append(environment.javaVersion()).append("` on `")
                .append(environment.osName()).append(' ').append(environment.osArch()).append("`\n");
        sb.append("- **Timestamp**: `").append(environment.timestampIso()).append("`\n\n");

        sb.append("| Scene | Category | Frames | Commits | Avg ms | P50 ms | P95 ms | P99 ms | FPS | Jank 60Hz | Dirty % | Status |\n");
        sb.append("| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | :--- |\n");
        for (var s : scenes) {
            sb.append("| `").append(s.id()).append("` | ").append(s.category())
                    .append(" | ").append(s.presentedFrames())
                    .append(" | ").append(s.commitCount())
                    .append(" | ").append(fmt2(s.avgFrameMs()))
                    .append(" | ").append(fmt2(s.p50Ms()))
                    .append(" | ").append(fmt2(s.p95Ms()))
                    .append(" | ").append(fmt2(s.p99Ms()))
                    .append(" | ").append(fmt1(s.fps()))
                    .append(" | ").append(fmt1(s.jank60Percent())).append('%')
                    .append(" | ").append(fmt1(s.dirtyTilePercent())).append('%')
                    .append(" | ").append(s.passed() ? "PASS" : "FAIL: " + s.error())
                    .append(" |\n");
        }

        if (diffs != null && !diffs.isEmpty()) {
            sb.append("\n## Baseline Comparison\n\n");
            sb.append("| Scene | Baseline FPS | Current FPS | Δ FPS | Baseline P95 ms | Current P95 ms | Δ P95 | Status |\n");
            sb.append("| :--- | ---: | ---: | ---: | ---: | ---: | ---: | :--- |\n");
            for (var d : diffs) {
                sb.append("| `").append(d.id()).append("` | ")
                        .append(fmt1(d.baselineFps())).append(" | ")
                        .append(fmt1(d.currentFps())).append(" | ")
                        .append(signedFmt1(d.deltaFpsPercent())).append("% | ")
                        .append(fmt2(d.baselineP95Ms())).append(" | ")
                        .append(fmt2(d.currentP95Ms())).append(" | ")
                        .append(signedFmt1(d.deltaP95Percent())).append("% | ")
                        .append(d.status().name()).append(" |\n");
            }
        }
        return sb.toString();
    }

    /// Serializes this report to deterministic formatted JSON with zero reflection.
    public String toJSON() {
        var sb = new StringBuilder(4096);
        sb.append("{\n");
        sb.append("  \"weightedFps\": ").append(num(weightedFps)).append(",\n");
        sb.append("  \"environment\": {\n");
        field(sb, "javaVersion", environment.javaVersion(), true, 4);
        field(sb, "osName", environment.osName(), true, 4);
        field(sb, "osArch", environment.osArch(), true, 4);
        field(sb, "platformId", environment.platformId(), true, 4);
        field(sb, "backendId", environment.backendId(), true, 4);
        field(sb, "adapterName", environment.adapterName(), true, 4);
        field(sb, "viewportWidth", environment.viewportWidth(), true, 4);
        field(sb, "viewportHeight", environment.viewportHeight(), true, 4);
        field(sb, "scaleFactor", environment.scaleFactor(), true, 4);
        field(sb, "pacingMode", environment.pacingMode(), true, 4);
        field(sb, "warmupFrames", environment.warmupFrames(), true, 4);
        field(sb, "measureFrames", environment.measureFrames(), true, 4);
        field(sb, "timestampIso", environment.timestampIso(), false, 4);
        sb.append("  },\n");
        sb.append("  \"scenes\": [\n");
        for (int i = 0; i < scenes.size(); i++) {
            var s = scenes.get(i);
            sb.append("    {\n");
            field(sb, "id", s.id(), true, 6);
            field(sb, "title", s.title(), true, 6);
            field(sb, "category", s.category(), true, 6);
            field(sb, "weight", s.weight(), true, 6);
            field(sb, "presentedFrames", s.presentedFrames(), true, 6);
            field(sb, "commitCount", s.commitCount(), true, 6);
            field(sb, "wallDurationMs", s.wallDurationMs(), true, 6);
            field(sb, "avgFrameMs", s.avgFrameMs(), true, 6);
            field(sb, "p50Ms", s.p50Ms(), true, 6);
            field(sb, "p95Ms", s.p95Ms(), true, 6);
            field(sb, "p99Ms", s.p99Ms(), true, 6);
            field(sb, "fps", s.fps(), true, 6);
            field(sb, "jank60Percent", s.jank60Percent(), true, 6);
            field(sb, "jank120Percent", s.jank120Percent(), true, 6);
            field(sb, "avgCommitMs", s.avgCommitMs(), true, 6);
            field(sb, "p95CommitMs", s.p95CommitMs(), true, 6);
            field(sb, "avgPresentMs", s.avgPresentMs(), true, 6);
            field(sb, "acquireWaitMs", s.acquireWaitMs(), true, 6);
            field(sb, "rasterMs", s.rasterMs(), true, 6);
            field(sb, "submitMs", s.submitMs(), true, 6);
            field(sb, "dirtyTilePercent", s.dirtyTilePercent(), true, 6);
            field(sb, "avgDamageRects", s.avgDamageRects(), true, 6);
            field(sb, "avgSyncedBytes", s.avgSyncedBytes(), true, 6);
            field(sb, "expectZeroSteadyCommits", s.expectZeroSteadyCommits(), true, 6);
            field(sb, "idleAudit", s.idleAudit(), true, 6);
            field(sb, "passed", s.passed(), true, 6);
            fieldNullable(sb, "error", s.error(), false, 6);
            sb.append("    }").append(i + 1 < scenes.size() ? ",\n" : "\n");
        }
        sb.append("  ]\n");
        sb.append("}\n");
        return sb.toString();
    }

    /// Parses a JSON report written by {@link #toJSON()} using a zero-reflection recursive-descent parser.
    public static BenchmarkReport fromJSON(String json) {
        var root = asObject(new JSONParser(json).parse());
        var envObj = asObject(root.get("environment"));
        var env = new EnvironmentInfo(
                str(envObj, "javaVersion"),
                str(envObj, "osName"),
                str(envObj, "osArch"),
                str(envObj, "platformId"),
                str(envObj, "backendId"),
                str(envObj, "adapterName"),
                (int) lng(envObj, "viewportWidth"),
                (int) lng(envObj, "viewportHeight"),
                (float) dbl(envObj, "scaleFactor"),
                str(envObj, "pacingMode"),
                (int) lng(envObj, "warmupFrames"),
                (int) lng(envObj, "measureFrames"),
                str(envObj, "timestampIso"));
        var sceneArr = asArray(root.get("scenes"));
        var scenes = new ArrayList<SceneResult>(sceneArr.size());
        for (Object item : sceneArr) {
            var o = asObject(item);
            scenes.add(new SceneResult(
                    str(o, "id"),
                    str(o, "title"),
                    str(o, "category"),
                    (float) dbl(o, "weight"),
                    (int) lng(o, "presentedFrames"),
                    (int) lng(o, "commitCount"),
                    dbl(o, "wallDurationMs"),
                    dbl(o, "avgFrameMs"),
                    dbl(o, "p50Ms"),
                    dbl(o, "p95Ms"),
                    dbl(o, "p99Ms"),
                    dbl(o, "fps"),
                    dbl(o, "jank60Percent"),
                    dbl(o, "jank120Percent"),
                    dbl(o, "avgCommitMs"),
                    dbl(o, "p95CommitMs"),
                    dbl(o, "avgPresentMs"),
                    dbl(o, "acquireWaitMs"),
                    dbl(o, "rasterMs"),
                    dbl(o, "submitMs"),
                    dbl(o, "dirtyTilePercent"),
                    dbl(o, "avgDamageRects"),
                    lng(o, "avgSyncedBytes"),
                    bool(o, "expectZeroSteadyCommits"),
                    bool(o, "idleAudit"),
                    bool(o, "passed"),
                    nullableStr(o, "error")));
        }
        double weighted = root.containsKey("weightedFps") ? dbl(root, "weightedFps") : 0.0;
        return new BenchmarkReport(env, scenes, weighted);
    }

    private static void field(StringBuilder sb, String key, String value, boolean comma, int indent) {
        sb.append(" ".repeat(indent)).append('"').append(key).append("\": ");
        appendJSONString(sb, value);
        if (comma) sb.append(',');
        sb.append('\n');
    }

    private static void fieldNullable(StringBuilder sb, String key, @Nullable String value, boolean comma, int indent) {
        sb.append(" ".repeat(indent)).append('"').append(key).append("\": ");
        if (value == null) sb.append("null");
        else appendJSONString(sb, value);
        if (comma) sb.append(',');
        sb.append('\n');
    }

    private static void field(StringBuilder sb, String key, long value, boolean comma, int indent) {
        sb.append(" ".repeat(indent)).append('"').append(key).append("\": ").append(value);
        if (comma) sb.append(',');
        sb.append('\n');
    }

    private static void field(StringBuilder sb, String key, double value, boolean comma, int indent) {
        sb.append(" ".repeat(indent)).append('"').append(key).append("\": ").append(num(value));
        if (comma) sb.append(',');
        sb.append('\n');
    }

    private static void field(StringBuilder sb, String key, boolean value, boolean comma, int indent) {
        sb.append(" ".repeat(indent)).append('"').append(key).append("\": ").append(value);
        if (comma) sb.append(',');
        sb.append('\n');
    }

    private static void appendJSONString(StringBuilder sb, String value) {
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        sb.append('"');
    }

    private static String num(double value) {
        return Double.isFinite(value) ? String.format(Locale.ROOT, "%.4f", value) : "0";
    }

    private static String fmt1(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String fmt2(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String signedFmt1(double value) {
        return String.format(Locale.ROOT, "%+.1f", value);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, @Nullable Object> asObject(@Nullable Object value) {
        if (value instanceof Map<?, ?> map) return (Map<String, @Nullable Object>) map;
        throw new IllegalArgumentException("Expected JSON object");
    }

    @SuppressWarnings("unchecked")
    private static List<@Nullable Object> asArray(@Nullable Object value) {
        if (value instanceof List<?> list) return (List<@Nullable Object>) list;
        throw new IllegalArgumentException("Expected JSON array");
    }

    private static String str(Map<String, @Nullable Object> o, String key) {
        Object v = o.get(key);
        if (v instanceof String s) return s;
        throw new IllegalArgumentException("Expected string field: " + key);
    }

    private static @Nullable String nullableStr(Map<String, @Nullable Object> o, String key) {
        Object v = o.get(key);
        if (v == null) return null;
        if (v instanceof String s) return s;
        throw new IllegalArgumentException("Expected nullable string field: " + key);
    }

    private static double dbl(Map<String, @Nullable Object> o, String key) {
        Object v = o.get(key);
        if (v instanceof Number n) return n.doubleValue();
        throw new IllegalArgumentException("Expected number field: " + key);
    }

    private static long lng(Map<String, @Nullable Object> o, String key) {
        Object v = o.get(key);
        if (v instanceof Number n) return n.longValue();
        throw new IllegalArgumentException("Expected integer field: " + key);
    }

    private static boolean bool(Map<String, @Nullable Object> o, String key) {
        Object v = o.get(key);
        if (v instanceof Boolean b) return b;
        throw new IllegalArgumentException("Expected boolean field: " + key);
    }

    /// Minimal pure-Java recursive-descent JSON parser.
    @NotNullByDefault
    private static final class JSONParser {
        private final String input;
        private int pos;

        JSONParser(String input) {
            this.input = Objects.requireNonNull(input, "input");
        }

        @Nullable Object parse() {
            skipWhitespace();
            @Nullable Object value = parseValue();
            skipWhitespace();
            if (pos != input.length()) {
                throw new IllegalArgumentException("Trailing JSON content at offset " + pos);
            }
            return value;
        }

        private @Nullable Object parseValue() {
            skipWhitespace();
            if (pos >= input.length()) throw new IllegalArgumentException("Unexpected end of JSON");
            return switch (input.charAt(pos)) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> expectLiteral("true", Boolean.TRUE);
                case 'f' -> expectLiteral("false", Boolean.FALSE);
                case 'n' -> expectLiteral("null", null);
                default -> parseNumber();
            };
        }

        private Map<String, @Nullable Object> parseObject() {
            pos++; // '{'
            var map = new LinkedHashMap<String, @Nullable Object>();
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                String key = parseString();
                skipWhitespace();
                expect(':');
                map.put(key, parseValue());
                skipWhitespace();
                if (peek('}')) {
                    pos++;
                    return map;
                }
                expect(',');
            }
        }

        private List<@Nullable Object> parseArray() {
            pos++; // '['
            var list = new ArrayList<@Nullable Object>();
            skipWhitespace();
            if (peek(']')) {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipWhitespace();
                if (peek(']')) {
                    pos++;
                    return list;
                }
                expect(',');
            }
        }

        private String parseString() {
            expect('"');
            var sb = new StringBuilder();
            while (pos < input.length()) {
                char c = input.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= input.length()) throw new IllegalArgumentException("Unterminated escape");
                    char esc = input.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > input.length()) throw new IllegalArgumentException("Incomplete unicode escape");
                            sb.append((char) Integer.parseInt(input.substring(pos, pos + 4), 16));
                            pos += 4;
                        }
                        default -> throw new IllegalArgumentException("Invalid escape: \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private Number parseNumber() {
            int start = pos;
            if (peek('-')) pos++;
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) pos++;
            boolean floating = false;
            if (peek('.')) {
                floating = true;
                pos++;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) pos++;
            }
            if (peek('e') || peek('E')) {
                floating = true;
                pos++;
                if (peek('+') || peek('-')) pos++;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) pos++;
            }
            String token = input.substring(start, pos);
            return floating ? Double.parseDouble(token) : Long.parseLong(token);
        }

        private @Nullable Object expectLiteral(String literal, @Nullable Object value) {
            if (!input.startsWith(literal, pos)) {
                throw new IllegalArgumentException("Expected " + literal + " at offset " + pos);
            }
            pos += literal.length();
            return value;
        }

        private boolean peek(char c) {
            return pos < input.length() && input.charAt(pos) == c;
        }

        private void expect(char c) {
            if (!peek(c)) throw new IllegalArgumentException("Expected '" + c + "' at offset " + pos);
            pos++;
        }

        private void skipWhitespace() {
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++;
                else break;
            }
        }
    }
}
