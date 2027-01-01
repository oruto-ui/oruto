package org.glavo.oruto.example.benchmark.tests;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.example.benchmark.BenchmarkConfig;
import org.glavo.oruto.example.benchmark.BenchmarkReport;
import org.glavo.oruto.example.benchmark.BenchmarkRunner;
import org.glavo.oruto.example.benchmark.scenes.BenchmarkSceneRegistry;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// End-to-end headless verification of all 12 benchmark scenes, partial-damage ratios,
/// zero-commit compositor motion, idle zero-wakeup audit, JSON round-trip, and baseline diffing.
@NotNullByDefault
final class BenchmarkSuiteHeadlessTest {
    /// Runs all 12 scenes headlessly and verifies invariants across the entire suite.
    @Test
    void runsAllTwelveScenesHeadlesslyAndVerifiesInvariants(@TempDir Path tempDir) throws Exception {
        var config = BenchmarkConfig.parse(new String[]{
                "--headless",
                "--size=960x540",
                "--warmup-frames=1",
                "--measure-frames=4"
        });
        var scenes = BenchmarkSceneRegistry.all();
        assertEquals(12, scenes.size());

        var report = BenchmarkRunner.runHeadless(config, scenes);
        assertEquals(12, report.scenes().size());
        assertTrue(report.allPassed(), () -> "Failed scenes:\n" + report.toMarkdown(null));
        assertTrue(report.weightedFps() > 0.0);

        for (var r : report.scenes()) {
            if (r.id().equals("compositor_zero_commit")) {
                assertEquals(0, r.commitCount(), "compositor_zero_commit must perform 0 UI commits");
            }
            if (r.id().equals("partial_damage_matrix") || r.id().equals("sweep_chart_telemetry")) {
                assertTrue(r.dirtyTilePercent() < 15.0,
                        r.id() + " dirtyTilePercent expected < 15%, got " + r.dirtyTilePercent());
            }
            if (r.id().equals("idle_zero_wakeup")) {
                assertEquals(0, r.commitCount(), "idle_zero_wakeup must perform 0 commits");
                assertEquals(0, r.presentedFrames(), "idle_zero_wakeup must present 0 frames");
            }
        }

        // JSON serialization round-trip.
        String json = report.toJSON();
        var parsed = BenchmarkReport.fromJSON(json);
        assertEquals(report.scenes().size(), parsed.scenes().size());
        assertEquals(report.environment().backendId(), parsed.environment().backendId());
        assertEquals(report.scenes().getFirst().id(), parsed.scenes().getFirst().id());

        Path jsonFile = tempDir.resolve("report.json");
        Files.writeString(jsonFile, json);
        assertEquals(parsed.scenes().size(), BenchmarkReport.fromJSON(Files.readString(jsonFile)).scenes().size());

        // Simulated baseline regression (> 10% slowdown).
        var fasterBaselineScenes = new ArrayList<BenchmarkReport.SceneResult>();
        for (var s : report.scenes()) {
            if (s.id().equals("sdf_cards_opaque")) {
                fasterBaselineScenes.add(new BenchmarkReport.SceneResult(
                        s.id(), s.title(), s.category(), s.weight(),
                        s.presentedFrames(), s.commitCount(), s.wallDurationMs(),
                        s.avgFrameMs() * 0.5, s.p50Ms() * 0.5, s.p95Ms() * 0.5, s.p99Ms() * 0.5,
                        s.fps() * 2.0, s.jank60Percent(), s.jank120Percent(),
                        s.avgCommitMs(), s.p95CommitMs(), s.avgPresentMs(),
                        s.acquireWaitMs(), s.rasterMs(), s.submitMs(),
                        s.dirtyTilePercent(), s.avgDamageRects(), s.avgSyncedBytes(),
                        s.expectZeroSteadyCommits(), s.idleAudit(), s.passed(), s.error()));
            } else {
                fasterBaselineScenes.add(s);
            }
        }
        var baseline = BenchmarkReport.create(report.environment(), fasterBaselineScenes);
        var diffs = report.diffAgainst(baseline, 10.0);
        var cardDiff = diffs.stream().filter(d -> d.id().equals("sdf_cards_opaque")).findFirst().orElseThrow();
        assertEquals(BenchmarkReport.DiffStatus.REGRESSION, cardDiff.status());
        String markdown = report.toMarkdown(diffs);
        assertTrue(markdown.contains("REGRESSION"));
        assertTrue(markdown.contains("Baseline Comparison"));
    }

    /// Verifies CLI parsing for `--smoke`, `--no-warmup`, `--scenes`, and `--size`.
    @Test
    void parsesCliOptionsCleanly() {
        var smoke = BenchmarkConfig.parse(new String[]{"--smoke"});
        assertTrue(smoke.headless());
        assertTrue(smoke.smoke());
        assertEquals(1, smoke.warmupFrames());
        assertEquals(3, smoke.measureFrames());
        assertEquals(List.of("sdf_cards_opaque", "sweep_chart_telemetry"), smoke.sceneFilter());

        var custom = BenchmarkConfig.parse(new String[]{
                "--size=1920x1080", "--scale=2.0", "--no-warmup", "--pacing=vsync",
                "--scenes=sdf_cards_opaque,optical_glass_layers", "--regression-threshold=5"
        });
        assertEquals(new Size(1920, 1080), custom.size());
        assertEquals(2.0f, custom.scale());
        assertEquals(0, custom.warmupFrames());
        assertEquals(BenchmarkConfig.PacingMode.VSYNC, custom.pacing());
        assertEquals(List.of("sdf_cards_opaque", "optical_glass_layers"), custom.sceneFilter());
        assertEquals(5.0, custom.regressionThresholdPercent());
    }

    /// Headless TypographyMultilingualScene and ImageNinePatchMeshScene must rasterize non-blank pixels via AppAssets.
    @Test
    void typographyAndImageScenesRasterizeNonBlankPixels() {
        var config = BenchmarkConfig.parse(new String[]{
                "--headless",
                "--size=640x360",
                "--warmup-frames=0",
                "--measure-frames=1",
                "--scenes=typography_multilingual,image_ninepatch_mesh"
        });
        var scenes = BenchmarkSceneRegistry.select(config.sceneFilter());
        assertEquals(2, scenes.size());
        var report = BenchmarkRunner.runHeadless(config, scenes);
        assertTrue(report.allPassed(), () -> "Failed scenes:\n" + report.toMarkdown(null));
        for (var r : report.scenes()) {
            assertTrue(r.presentedFrames() >= 1, r.id() + " must present at least 1 frame");
            assertTrue(r.avgSyncedBytes() > 0.0 || r.dirtyTilePercent() > 0.0,
                    r.id() + " must rasterize non-blank pixels");
        }
    }
}
