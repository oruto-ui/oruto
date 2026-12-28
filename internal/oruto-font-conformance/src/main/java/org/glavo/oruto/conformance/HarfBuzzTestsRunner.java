package org.glavo.oruto.conformance;

import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;
import java.io.*;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import org.glavo.oruto.text.ConformanceShaper;

/// Runs frozen expectations with optional live HarfBuzz verification.
@NotNullByDefault
public final class HarfBuzzTestsRunner {
    /// Glyph, optional cluster, offset pair and one or two advance components.
    private static final Pattern GLYPH = Pattern.compile(
            "([^=@+]+)(?:=(\\d+))?(?:@(-?\\d+),(-?\\d+))?(?:\\+(-?\\d+)(?:,(-?\\d+))?)?");

    /// Result of one non-comment line.
    @NotNullByDefault
    public record Result(String file, int line, String script, String status, String detail) {}

    /// No instances.
    private HarfBuzzTestsRunner() {}

    /// Reads the bundled reference file on every host.
    public static @Unmodifiable List<Result> bundled(boolean live) throws IOException {
        try (var input = Objects.requireNonNull(HarfBuzzTestsRunner.class.getResourceAsStream("/bundled.tests"))) {
            return run("bundled.tests", null, new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().toList(), live);
        }
    }

    /// Compares the same synthetic SFNT bytes against the native shaper without intermediate files.
    public static @Unmodifiable List<Result> synthetic() {
        var results = new ArrayList<Result>();
        org.glavo.oruto.text.tests.SyntheticShapes.visit((line, bytes) -> {
            var run = ShapeCase.parse(line);
            var fonts = FontCollection.parse(MemorySegment.ofArray(bytes));
            try (var hb = new HarfBuzzShapingOracle(fonts)) {
                var actual = ConformanceShaper.shape(fonts.face(0), run);
                var reference = hb.shape(run);
                var diff = ShapingDiffResult.compare(actual, reference, true, true);
                results.add(new Result(run.font(), results.size() + 1, run.script(), diff.passed() ? "PASS" : "FAIL",
                        diff.passed() ? "" : ConformanceDiagnostics.shaping(run, diff, actual, reference)));
            }
        });
        return List.copyOf(results);
    }

    /// Runs an optional checkout with font paths relative to each test file.
    public static @Unmodifiable List<Result> external(boolean live) throws IOException {
        @Nullable var path = System.getProperty("oruto.conformance.harfbuzzDir");
        if (path == null) return List.of();
        var root = Path.of(path).toRealPath();
        var results = new ArrayList<Result>();
        try (var paths = Files.walk(root)) {
            for (var file : paths.filter(p -> p.toString().endsWith(".tests")).sorted().toList()) {
                results.addAll(run(root.relativize(file).toString(), file.getParent(), Files.readAllLines(file), live));
            }
        }
        if (results.isEmpty()) throw new IOException("No shaping cases under " + root);
        return List.copyOf(results);
    }

    /// Classifies unsupported categories separately from OpenType differences.
    private static @Unmodifiable List<Result> run(String file, @Nullable Path directory, List<String> lines, boolean live)
            throws IOException {
        var results = new ArrayList<Result>();
        var fonts = new HashMap<String, FontCollection>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String script = "unknown";
            if (file.toLowerCase(Locale.ROOT).matches(".*(morx|kerx|aat[-.]).*")) {
                results.add(new Result(file, i + 1, script, "EXPECTED_UNSUPPORTED_AAT", ""));
                continue;
            }
            try {
                var run = ShapeCase.parse(line);
                script = run.script();
                String name = directory == null ? run.font() : directory.resolve(run.font()).normalize().toString();
                @Nullable var fontsForRun = fonts.get(name);
                if (fontsForRun == null) {
                    fontsForRun = FontCollection.parse(MemorySegment.ofArray(FontCorpus.read(name)));
                    fonts.put(name, fontsForRun);
                }
                try (@Nullable var hb = live ? new HarfBuzzShapingOracle(fontsForRun) : null) {
                    var expected = expected(run, hb);
                    var actual = ConformanceShaper.shape(fontsForRun.face(0), run);
                    var frozen = ShapingDiffResult.compare(actual, expected, run.clusters(), run.positions());
                    var reference = hb == null ? expected : hb.shape(run);
                    var diff = ShapingDiffResult.compare(actual, reference, hb != null || run.clusters(),
                            hb != null || run.positions());
                    String status = diff.passed() && frozen.passed() ? "PASS" : "FAIL";
                    results.add(new Result(file, i + 1, script, status, status.equals("PASS") ? ""
                            : ConformanceDiagnostics.shaping(run, diff.passed() ? frozen : diff, actual, reference)
                            + " frozen=" + ConformanceDiagnostics.format(expected)));
                }
            } catch (UnsupportedOperationException ex) {
                results.add(new Result(file, i + 1, script, "UNSUPPORTED", ex.toString()));
            } catch (FontException | IllegalArgumentException | IOException ex) {
                results.add(new Result(file, i + 1, script, "ERROR", ex.toString()));
            }
        }
        return List.copyOf(results);
    }

    /// Parses numeric or named glyph identifiers and signed design positions.
    public static @Unmodifiable List<ShapedGlyph> expected(ShapeCase run, @Nullable HarfBuzzShapingOracle hb) {
        String spec = run.expected();
        if (!spec.startsWith("[") || !spec.endsWith("]")) throw new IllegalArgumentException(spec);
        if (spec.equals("[]")) return List.of();
        var result = new ArrayList<ShapedGlyph>();
        for (String item : spec.substring(1, spec.length() - 1).split("\\|", -1)) {
            var match = GLYPH.matcher(item);
            if (!match.matches() || run.clusters() && match.group(2) == null
                    || run.positions() && match.group(5) == null) throw new IllegalArgumentException(item);
            String name = match.group(1);
            int id;
            if (name.matches("(gid)?[0-9]+")) id = Integer.parseInt(name.replace("gid", ""));
            else if (hb != null && !run.numeric()) id = hb.glyphId(name);
            else throw new UnsupportedOperationException("Unresolved glyph " + name);
            int[] values = new int[5];
            for (int i = 0; i < values.length; i++) {
                @Nullable var number = match.group(i + 2);
                if (number != null) values[i] = Integer.parseInt(number);
            }
            result.add(new ShapedGlyph(id, values[0], values[3], values[4], values[1], values[2]));
        }
        return List.copyOf(result);
    }

    /// Groups verdicts by file or script, preserving every status in the denominator.
    public static @Unmodifiable Map<String, Map<String, Long>> counts(List<Result> cases, boolean byFile) {
        var totals = new TreeMap<String, Map<String, Long>>();
        for (var row : cases) {
            totals.computeIfAbsent(byFile ? row.file() : row.script(), ignored -> new TreeMap<>())
                    .merge(row.status(), 1L, Long::sum);
        }
        totals.replaceAll((key, value) -> Collections.unmodifiableMap(value));
        return Collections.unmodifiableMap(totals);
    }
}
