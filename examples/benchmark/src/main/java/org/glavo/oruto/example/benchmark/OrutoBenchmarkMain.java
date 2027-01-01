package org.glavo.oruto.example.benchmark;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.example.benchmark.scenes.BenchmarkScene;
import org.glavo.oruto.example.benchmark.scenes.BenchmarkSceneRegistry;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// CLI entry point for the end-to-end Oruto render benchmark suite (`:examples:benchmark`).
@NotNullByDefault
public final class OrutoBenchmarkMain {
    /// Entry point only.
    private OrutoBenchmarkMain() {}

    /// Parses CLI options, executes the selected scenes headlessly or windowed, and prints/writes reports.
    public static void main(String @Unmodifiable [] args) throws IOException {
        for (String arg : args) {
            if (arg.equals("--help") || arg.equals("-h")) {
                System.out.println(BenchmarkConfig.usage());
                return;
            }
        }
        var config = BenchmarkConfig.parse(args);
        if (config.listScenes()) {
            for (var scene : BenchmarkSceneRegistry.all()) {
                System.out.printf("%-26s [%-10s] %s%n", scene.id(), scene.category(), scene.description());
            }
            return;
        }

        List<BenchmarkScene> scenes = BenchmarkSceneRegistry.select(config.sceneFilter());
        @Nullable BenchmarkReport baseline = null;
        if (config.baselinePath() != null) {
            String baselineJson = Files.readString(config.baselinePath(), StandardCharsets.UTF_8);
            baseline = BenchmarkReport.fromJSON(baselineJson);
        }

        if (config.headless()) {
            var report = BenchmarkRunner.runHeadless(config, scenes);
            @Nullable var diffs = baseline != null
                    ? report.diffAgainst(baseline, config.regressionThresholdPercent()) : null;
            String markdown = report.toMarkdown(diffs);
            System.out.println(markdown);
            try {
                writeReportsIfConfigured(config, report, markdown);
            } catch (IOException ex) {
                System.err.println("Failed to write benchmark report: " + ex.getMessage());
                System.exit(1);
            }
            if (!report.allPassed()) {
                throw new IllegalStateException("One or more benchmark scenes failed invariants");
            }
            if (config.smoke()) {
                System.out.println("Oruto Benchmark smoke OK");
            }
            return;
        }

        var providers = ServiceLoader.load(PlatformHostProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .toList();
        var provider = OrutoApp.selectPlatform(config.platform(), providers);
        var settings = provider.kind() == PlatformHostKind.WEB ? config.webOptions() : Map.<String, String>of();
        try (var host = provider.create(settings)) {
            BenchmarkRunner.runWindowed(host, config, scenes, baseline);
        }
    }

    /// Writes JSON and Markdown reports when `--report` or `--markdown` paths are configured.
    static void writeReportsIfConfigured(BenchmarkConfig config, BenchmarkReport report, String markdown)
            throws IOException {
        if (config.reportPath() != null) {
            var parent = config.reportPath().toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(config.reportPath(), report.toJSON(), StandardCharsets.UTF_8);
        }
        if (config.markdownPath() != null) {
            var parent = config.markdownPath().toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(config.markdownPath(), markdown, StandardCharsets.UTF_8);
        }
    }
}
