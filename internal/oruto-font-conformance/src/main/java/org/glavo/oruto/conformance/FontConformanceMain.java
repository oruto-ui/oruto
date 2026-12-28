package org.glavo.oruto.conformance;

import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/// Writes a Markdown scorecard for the bundled and opt-in corpora.
@NotNullByDefault
public final class FontConformanceMain {
    /// No instances.
    private FontConformanceMain() {}

    /// Runs the available references and always includes the portable consistency sweep.
    public static void main(String[] args) throws IOException {
        var directory = Path.of(System.getProperty("oruto.conformance.reportDir", "build/reports/conformance"));
        Files.createDirectories(directory);
        var file = directory.resolve("scorecard.md");
        boolean live = LwjglOracleSupport.isAvailable();
        var out = new StringBuilder("# Font conformance\n\n");
        if (live) {
            freeType(out);
        } else {
            out.append("Native libraries unavailable. Only frozen shaping and valid-input checks ran.\n\n");
        }
        var bundled = HarfBuzzTestsRunner.bundled(live);
        var upstream = HarfBuzzTestsRunner.external(live);
        out.append("## HarfBuzz Shaping Parity\n\n");
        shaping(out, "Bundled shaping", bundled);
        if (live) shaping(out, "Synthetic shaping", HarfBuzzTestsRunner.synthetic());
        if (!upstream.isEmpty()) shaping(out, "External shaping", upstream);
        var sample = FontConsistencySweep.run();
        out.append("## Valid-input consistency summary\n\n")
                .append("Seed ").append(sample.seed()).append(" passed ").append(sample.iterations())
                .append(" iterations and ").append(sample.glyphs()).append(" glyph comparisons.\n\n")
                .append("The sweep samples unchanged bundled fonts in NONE, SMOOTH, STRONG and AUTO_LIGHT modes at 0.5, 8, 12, 14.5, 24 and 1000 px.\n");
        Files.writeString(file, out);
        System.out.println("Wrote " + file);
    }

    /// Combined parity and fauntlet output for one font file.
    @NotNullByDefault
    private record FontAudit(List<FontParityReport> reports, FauntletComparer.Summary fauntlet) {}

    /// Shared fauntlet configuration used in the scorecard summary.
    private static final FauntletOptions.Config SCORECARD_FAUNTLET = new FauntletOptions.Config(
            FauntletOptions.DEFAULT_PPEM_SIZES,
            FauntletOptions.DEFAULT_VAR_COORDS,
            List.of(FauntletHinting.Mode.NONE,
                    new FauntletHinting.Mode(FauntletHinting.Engine.INTERPRETER, FauntletHinting.Target.NORMAL)),
            false, false, false, 1);

    /// Reports external failures individually so one unsupported font cannot hide later results.
    private static void freeType(StringBuilder out) throws IOException {
        var reports = new ArrayList<FontParityReport>();
        var fauntlet = new ArrayList<FauntletComparer.Summary>();
        var errors = new ArrayList<String>();
        try (var oracle = new FreeTypeParityOracle(); var comparer = new FauntletComparer()) {
            for (var name : FontCorpus.BUNDLED) {
                byte[] bytes = FontCorpus.read(name);
                reports.addAll(oracle.compare(name, bytes, List.of()));
                fauntlet.add(comparer.compare(name, bytes, SCORECARD_FAUNTLET, null, null));
            }
        }
        var paths = FontCorpus.external();
        if (!paths.isEmpty()) {
            int workers = Integer.parseInt(System.getProperty("oruto.conformance.workers",
                    Integer.toString(Math.min(4, Runtime.getRuntime().availableProcessors()))));
            if (workers < 1 || workers > 16) throw new IllegalArgumentException("Expected 1 to 16 workers");
            try (var pool = Executors.newFixedThreadPool(Math.min(workers, paths.size()))) {
                var results = paths.stream().map(name -> pool.submit(() -> external(name))).toList();
                // Consume futures in discovery order to keep the report reproducible.
                for (int i = 0; i < results.size(); i++) {
                    try {
                        var audit = results.get(i).get();
                        reports.addAll(audit.reports());
                        fauntlet.add(audit.fauntlet());
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted font comparison", ex);
                    } catch (ExecutionException ex) {
                        var cause = ex.getCause();
                        if (cause instanceof IOException || cause instanceof FontException
                                || cause instanceof IllegalArgumentException) errors.add(paths.get(i) + " " + cause);
                        else throw new IOException("Comparing " + paths.get(i), cause);
                    }
                }
            }
        }
        out.append("## FreeType Unhinted Parity\n\n")
                .append("Exact metrics, Unicode mappings and design advances. Scaled advances allow 1/64 px, ")
                .append("control bounds allow 0.001 em and each 32 px unhinted glyph requires 26 dB.\n\n")
                .append("| Face | Checks | Failed | Passed | First differences |\n|---|---:|---:|---:|---|\n");
        long checks = 0, failed = 0;
        for (var row : reports) {
            out.append("| ").append(escape(row.name())).append(" | ").append(row.checks())
                    .append(" | ").append(row.failures()).append(" | ")
                    .append(rate(row.checks() - row.failures(), row.checks())).append(" | ")
                    .append(escape(String.join(", ", row.examples()))).append(" |\n");
            checks += row.checks();
            failed += row.failures();
        }
        out.append("\nOverall ").append(rate(checks - failed, checks)).append(" of ").append(checks)
                .append(" completed checks passed. External load errors excluded from this rate: ")
                .append(errors.size()).append(".\n\n");
        for (String error : errors) out.append("- ").append(escape(error)).append('\n');
        out.append("\n### Light Rendering vs FreeType LIGHT Diagnostics\n\n")
                .append("8-bit coverage. The 12, 14 and 16 px rows compare native CFF or automatic TrueType fitting with FreeType LIGHT ")
                .append("for diagnostics only. Edges use visible ink on both sides, excluding transparent padding. ")
                .append("Oversampled counts FreeType glyphs with the overlap flag.\n\n")
                .append("| Face | px | Glyphs | Max delta | MSE | Worst MSE | PSNR (dB) | Top delta | Bottom delta | x-height delta | Oversampled |\n")
                .append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        long compactGlyphs = 0, compactDifferences = 0;
        for (var row : reports) {
            for (var c : row.coverage()) {
                if (row.compact() && c.ppem() != 32) {
                    compactGlyphs += c.glyphs();
                    compactDifferences += c.compactDifferences();
                }
                out.append(String.format(Locale.ROOT, "| %s | %d | %d | %d | %.3f | %.3f | %.2f | %d | %d | %s | %d |%n",
                        escape(row.name()), c.ppem(), c.glyphs(), c.maxDelta(), c.mse(), c.worstMse(),
                        c.psnr(), c.topDelta(), c.baselineDelta(), c.xHeightDelta() < 0 ? "n/a" : c.xHeightDelta(), c.oversampled()));
            }
        }
        if (compactGlyphs != 0) {
            out.append("\nExplicit CFF AUTO_LIGHT outlines with point or topology differences: ")
                    .append(compactDifferences).append(" of ").append(compactGlyphs).append(".\n");
        }
        out.append("\n### Unhinted raster differences\n\n")
                .append("Every original 26 dB failure counts above. Overlap counts native outlines with sampled ")
                .append("winding magnitude above one. The final column shows how many meet the same ")
                .append("threshold when FreeType oversamples the outline on the same pixel grid.\n\n")
                .append("| Face | Failed glyphs | Overlap | Within tolerance with oversampling |\n|---|---:|---:|---:|\n");
        for (var row : reports) {
            for (var c : row.coverage()) {
                if (c.rasterFailures() > 0) out.append("| ").append(escape(row.name())).append(" | ")
                        .append(c.rasterFailures()).append(" | ").append(c.overlapping()).append(" | ")
                        .append(c.overlapRecoveries()).append(" |\n");
            }
        }
        nativeResults(out, reports, false);
        nativeResults(out, reports, true);
        fauntletResults(out, fauntlet);
    }

    /// Each worker owns a native library, callback set and independent outline scratch.
    private static FontAudit external(String name) throws IOException {
        System.out.println("Comparing " + name);
        byte[] data = FontCorpus.read(name);
        try (var oracle = new FreeTypeParityOracle(); var comparer = new FauntletComparer()) {
            var results = new ArrayList<>(oracle.compare(name, data, List.of()));
            var collection = FontCollection.parse(MemorySegment.ofArray(data));
            var probes = new LinkedHashSet<List<VariationSetting>>();
            for (int i = 0; i < collection.faceCount(); i++) {
                probes.addAll(FontCorpus.probes(collection.face(i)));
            }
            for (var probe : probes) {
                results.addAll(oracle.compare(name + " " + probe, data, probe));
            }
            var summary = comparer.compare(name, data, SCORECARD_FAUNTLET, null, null);
            return new FontAudit(List.copyOf(results), summary);
        }
    }

    /// Summarizes regularized command-level path and advance comparisons across sizes and normalized coordinates.
    private static void fauntletResults(StringBuilder out, List<FauntletComparer.Summary> summaries) {
        out.append("## Fauntlet Path-Element Parity\n\n")
                .append("Regularized path commands and advance widths across ppem `[0, 8, 16, 24.8, 50, 72, 113, 144]` ")
                .append("and normalized coordinates `[-1.0, -0.32, 0.0, 0.42, 1.0]` for `NONE` and `INTERPRETER(NORMAL)`.\n\n")
                .append("| Font | Faces | Instances | Glyphs | Outline mismatches | Advance mismatches | Errors | First difference |\n")
                .append("|---|---:|---:|---:|---:|---:|---:|---|\n");
        for (var s : summaries) {
            out.append("| ").append(escape(s.path())).append(" | ").append(s.faces())
                    .append(" | ").append(s.instances()).append(" | ").append(s.glyphs())
                    .append(" | ").append(s.outlineMismatches()).append(" | ").append(s.advanceMismatches())
                    .append(" | ").append(s.errors()).append(" | ")
                    .append(escape(s.samples().isEmpty() ? "" : s.samples().getFirst())).append(" |\n");
        }
        out.append('\n');
    }

    /// Separates cubic diagnostics from TrueType point parity.
    private static void nativeResults(StringBuilder out, List<FontParityReport> reports, boolean compact) {
        out.append(compact ? "\n### CFF1/CFF2 Native Hinting Parity\n\n" : "\n### TrueType v40 Native Hinting Parity\n\n")
                .append("NORMAL target, no embedded bitmaps. Differences include topology mismatches and ")
                .append("point or control box errors above 1/32 px on fitted outlines. Fallbacks are counted separately and included in gray and LCD metrics. LCD uses horizontal RGB samples. ")
                .append("Fitted peak is the largest absolute gray or LCD error excluding fallbacks.\n\n")
                .append("| Face | px | Glyphs | Fallbacks | Different | Topology | Max point (px) | Max box (px) | Gray MSE | Gray peak | LCD MSE | LCD peak | Fitted peak | First difference |\n")
                .append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        for (var row : reports) {
            if (row.compact() != compact) continue;
            for (var c : row.nativeCoverage()) {
                out.append(String.format(Locale.ROOT, "| %s | %d | %d | %d | %d | %d | %.5f | %.5f | %.9f | %d | %.9f | %d | %d | %s |%n",
                        escape(row.name()), c.ppem(), c.glyphs(), c.fallbacks(), c.different(), c.topology(), c.maxCoordDelta(),
                        c.maxBoundsDelta(), c.mse(), c.maxDelta(), c.lcdMse(), c.lcdMaxDelta(), c.fittedPeak(), escape(c.diagnostic())));
            }
        }
        out.append('\n');
    }

    /// Counts only exact or tolerance-compliant rows as passes.
    private static void shaping(StringBuilder out, String title, List<HarfBuzzTestsRunner.Result> results) {
        out.append("### ").append(title).append("\n\n")
                .append("Glyph IDs and clusters must match. Position tolerance is one design unit. ")
                .append("All rows contribute to the denominator, including unsupported cases.\n\n");
        for (boolean file : new boolean[]{false, true}) {
            out.append(file ? "| File" : "| Script").append(" | Passed | Rate | Verdicts |\n|---|---:|---:|---|\n");
            HarfBuzzTestsRunner.counts(results, file).forEach((key, counts) -> {
                long total = counts.values().stream().mapToLong(Long::longValue).sum();
                long passed = counts.getOrDefault("PASS", 0L);
                out.append("| ").append(escape(key)).append(" | ").append(passed).append('/').append(total)
                        .append(" | ").append(rate(passed, total)).append(" | ").append(counts).append(" |\n");
            });
            out.append('\n');
        }
        for (var row : results) {
            if (!row.status().equals("PASS")) {
                out.append("- ").append(escape(row.file())).append(':').append(row.line()).append(" **")
                        .append(row.status()).append("** ").append(escape(row.detail())).append('\n');
            }
        }
        out.append('\n');
    }

    /// Formats a locale-independent percentage.
    private static String rate(long passed, long total) {
        return total == 0 ? "n/a" : String.format(Locale.ROOT, "%.3f%%", 100.0 * passed / total);
    }

    /// Keeps file names and diagnostics within one Markdown cell.
    private static String escape(String value) {
        return value.replace("|", "\\|").replace("\r", " ").replace("\n", " ")
                .replace("<", "&lt;").replace(">", "&gt;");
    }
}
