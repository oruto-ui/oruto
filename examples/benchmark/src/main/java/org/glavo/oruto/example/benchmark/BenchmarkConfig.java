package org.glavo.oruto.example.benchmark;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable CLI configuration for the end-to-end Oruto benchmark suite.
@NotNullByDefault
public record BenchmarkConfig(
        boolean headless,
        boolean smoke,
        String platform,
        String backend,
        Size size,
        float scale,
        PacingMode pacing,
        int warmupFrames,
        int measureFrames,
        int sceneDurationMs,
        @Unmodifiable List<String> sceneFilter,
        @Nullable Path reportPath,
        @Nullable Path markdownPath,
        @Nullable Path baselinePath,
        double regressionThresholdPercent,
        boolean showHud,
        boolean listScenes,
        @Unmodifiable Map<String, String> webOptions
) {
    /// Default viewport width in logical pixels.
    public static final int DEFAULT_WIDTH = 1280;
    /// Default viewport height in logical pixels.
    public static final int DEFAULT_HEIGHT = 720;
    /// Default unmeasured warmup frame count.
    public static final int DEFAULT_WARMUP_FRAMES = 30;
    /// Default measured frame count per scene.
    public static final int DEFAULT_MEASURE_FRAMES = 120;
    /// Default target duration per scene in windowed mode.
    public static final int DEFAULT_SCENE_DURATION_MS = 2500;
    /// Default baseline regression threshold in percent.
    public static final double DEFAULT_REGRESSION_THRESHOLD_PERCENT = 10.0;
    /// Default scenes executed during `--smoke` verification.
    public static final @Unmodifiable List<String> SMOKE_SCENES = List.of("sdf_cards_opaque", "sweep_chart_telemetry");

    /// Benchmark frame scheduling policy.
    @NotNullByDefault
    public enum PacingMode {
        /// Measures maximum throughput without sleeping between frames.
        UNCAPPED("uncapped"),
        /// Paces presentation to refresh intervals for real VSync jank measurement.
        VSYNC("vsync");

        /// Lowercase CLI/report identifier.
        private final String id;

        /// Creates a pacing mode constant with its lowercase identifier.
        PacingMode(String id) {
            this.id = id;
        }

        /// Returns the lowercase CLI/report identifier.
        public String id() {
            return id;
        }
    }

    /// Validates dimensions, scale, counts, and freezes collections.
    public BenchmarkConfig {
        Objects.requireNonNull(platform, "platform");
        Objects.requireNonNull(backend, "backend");
        Objects.requireNonNull(size, "size");
        Objects.requireNonNull(pacing, "pacing");
        sceneFilter = List.copyOf(Objects.requireNonNull(sceneFilter, "sceneFilter"));
        webOptions = Map.copyOf(Objects.requireNonNull(webOptions, "webOptions"));
        if (!(size.width() >= 64f && size.height() >= 64f)
                || !Float.isFinite(size.width()) || !Float.isFinite(size.height())) {
            throw new IllegalArgumentException("Viewport size must be finite and at least 64x64: " + size);
        }
        if (!Float.isFinite(scale) || scale <= 0f) {
            throw new IllegalArgumentException("Scale must be finite and positive: " + scale);
        }
        if (warmupFrames < 0) {
            throw new IllegalArgumentException("warmupFrames must be >= 0: " + warmupFrames);
        }
        if (measureFrames <= 0) {
            throw new IllegalArgumentException("measureFrames must be > 0: " + measureFrames);
        }
        if (sceneDurationMs <= 0) {
            throw new IllegalArgumentException("sceneDurationMs must be > 0: " + sceneDurationMs);
        }
        if (!Double.isFinite(regressionThresholdPercent) || regressionThresholdPercent < 0.0) {
            throw new IllegalArgumentException("regressionThresholdPercent must be finite and >= 0: "
                    + regressionThresholdPercent);
        }
    }

    /// Returns a copy with an explicit viewport size.
    public BenchmarkConfig withSize(Size next) {
        return new BenchmarkConfig(headless, smoke, platform, backend, next, scale, pacing,
                warmupFrames, measureFrames, sceneDurationMs, sceneFilter, reportPath, markdownPath,
                baselinePath, regressionThresholdPercent, showHud, listScenes, webOptions);
    }

    /// Returns a copy with an explicit backend identifier.
    public BenchmarkConfig withBackend(String next) {
        return new BenchmarkConfig(headless, smoke, platform, next, size, scale, pacing,
                warmupFrames, measureFrames, sceneDurationMs, sceneFilter, reportPath, markdownPath,
                baselinePath, regressionThresholdPercent, showHud, listScenes, webOptions);
    }

    /// Parses benchmark CLI arguments.
    public static BenchmarkConfig parse(String @Unmodifiable [] args) {
        boolean headless = false;
        boolean smoke = false;
        String platform = "auto";
        String backend = "auto";
        Size size = new Size(DEFAULT_WIDTH, DEFAULT_HEIGHT);
        float scale = 1.0f;
        PacingMode pacing = PacingMode.UNCAPPED;
        int warmupFrames = DEFAULT_WARMUP_FRAMES;
        boolean explicitWarmup = false;
        int measureFrames = DEFAULT_MEASURE_FRAMES;
        boolean explicitMeasure = false;
        int sceneDurationMs = DEFAULT_SCENE_DURATION_MS;
        List<String> sceneFilter = List.of();
        @Nullable Path reportPath = null;
        @Nullable Path markdownPath = null;
        @Nullable Path baselinePath = null;
        double regressionThreshold = DEFAULT_REGRESSION_THRESHOLD_PERCENT;
        boolean showHud = true;
        boolean listScenes = false;
        var web = new HashMap<String, String>();
        web.put("web.host", "127.0.0.1");
        web.put("web.port", "0");
        web.put("web.requireAuth", "true");

        for (String arg : args) {
            if (arg.equals("--headless")) {
                headless = true;
            } else if (arg.equals("--smoke")) {
                smoke = true;
                headless = true;
            } else if (arg.equals("--no-warmup")) {
                warmupFrames = 0;
                explicitWarmup = true;
            } else if (arg.equals("--no-hud")) {
                showHud = false;
            } else if (arg.equals("--list")) {
                listScenes = true;
            } else if (arg.startsWith("--platform=")) {
                platform = arg.substring("--platform=".length()).strip().toLowerCase(Locale.ROOT);
                if ("headless".equals(platform)) {
                    headless = true;
                }
            } else if (arg.startsWith("--backend=")) {
                backend = arg.substring("--backend=".length()).strip().toLowerCase(Locale.ROOT);
            } else if (arg.startsWith("--size=")) {
                size = parseSize(arg.substring("--size=".length()).strip());
            } else if (arg.startsWith("--scale=")) {
                scale = Float.parseFloat(arg.substring("--scale=".length()).strip());
            } else if (arg.startsWith("--pacing=")) {
                String value = arg.substring("--pacing=".length()).strip().toLowerCase(Locale.ROOT);
                pacing = switch (value) {
                    case "uncapped" -> PacingMode.UNCAPPED;
                    case "vsync" -> PacingMode.VSYNC;
                    default -> throw new IllegalArgumentException("Expected --pacing=uncapped|vsync, got: " + value);
                };
            } else if (arg.startsWith("--warmup-frames=")) {
                warmupFrames = Integer.parseInt(arg.substring("--warmup-frames=".length()).strip());
                explicitWarmup = true;
            } else if (arg.startsWith("--measure-frames=")) {
                measureFrames = Integer.parseInt(arg.substring("--measure-frames=".length()).strip());
                explicitMeasure = true;
            } else if (arg.startsWith("--scene-duration-ms=")) {
                sceneDurationMs = Integer.parseInt(arg.substring("--scene-duration-ms=".length()).strip());
            } else if (arg.startsWith("--scenes=")) {
                String value = arg.substring("--scenes=".length()).strip();
                if (value.isEmpty() || value.equalsIgnoreCase("all")) {
                    sceneFilter = List.of();
                } else {
                    var ids = new ArrayList<String>();
                    for (String part : value.split(",")) {
                        String trimmed = part.strip();
                        if (!trimmed.isEmpty()) ids.add(trimmed);
                    }
                    sceneFilter = List.copyOf(ids);
                }
            } else if (arg.startsWith("--report=")) {
                reportPath = Path.of(arg.substring("--report=".length()).strip());
            } else if (arg.startsWith("--markdown=")) {
                markdownPath = Path.of(arg.substring("--markdown=".length()).strip());
            } else if (arg.startsWith("--baseline=")) {
                baselinePath = Path.of(arg.substring("--baseline=".length()).strip());
            } else if (arg.startsWith("--regression-threshold=")) {
                regressionThreshold = Double.parseDouble(arg.substring("--regression-threshold=".length()).strip());
            } else if (arg.equals("--web-no-auth")) {
                web.put("web.requireAuth", "false");
            } else if (arg.startsWith("--web-host=")) {
                web.put("web.host", arg.substring("--web-host=".length()));
            } else if (arg.startsWith("--web-port=")) {
                web.put("web.port", arg.substring("--web-port=".length()));
            } else if (arg.startsWith("--web-allowed-origins=")) {
                web.put("web.allowedOrigins", arg.substring("--web-allowed-origins=".length()));
            } else if (arg.startsWith("--theme=") || arg.startsWith("--locale=")) {
                // Accept standard example flags harmlessly when launched via shared tooling.
            } else {
                throw new IllegalArgumentException("Unknown benchmark option: " + arg);
            }
        }

        if (smoke) {
            if (!explicitWarmup) warmupFrames = 1;
            if (!explicitMeasure) measureFrames = 3;
            if (sceneFilter.isEmpty()) sceneFilter = SMOKE_SCENES;
            if ("auto".equals(platform)) platform = "headless";
            if ("auto".equals(backend)) backend = "cpu";
        }
        return new BenchmarkConfig(headless, smoke, platform, backend, size, scale, pacing,
                warmupFrames, measureFrames, sceneDurationMs, sceneFilter, reportPath, markdownPath,
                baselinePath, regressionThreshold, showHud, listScenes, web);
    }

    /// Parses a `WxH` logical viewport size literal.
    private static Size parseSize(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        int sep = lower.indexOf('x');
        if (sep <= 0 || sep >= lower.length() - 1) {
            throw new IllegalArgumentException("Expected --size=<WxH>, got: " + value);
        }
        int width = Integer.parseInt(lower.substring(0, sep).strip());
        int height = Integer.parseInt(lower.substring(sep + 1).strip());
        return new Size(width, height);
    }

    /// Returns a short human-readable CLI usage summary.
    public static String usage() {
        return """
                Oruto End-to-End Render Benchmark Suite
                Options:
                  --headless                          Run via VirtualOutputHost without opening a window
                  --smoke                             Run fast 2-scene headless verification
                  --platform=auto|win32|macos|xdg|sdl3|kms|web|headless
                  --backend=auto|cpu|d3d11|vulkan|metal|opengl|gles
                  --size=<WxH>                        Logical viewport size (default 1280x720)
                  --scale=<float>                     Display scale factor (default 1.0)
                  --pacing=uncapped|vsync             Scheduling mode (default uncapped)
                  --warmup-frames=<int>               Unmeasured warmup frames (default 30)
                  --no-warmup                         Skip warmup (for cold-start native-image)
                  --measure-frames=<int>              Measured frames per scene (default 120)
                  --scene-duration-ms=<int>           Target duration in windowed mode (default 2500)
                  --scenes=<csv|all>                  Run all scenes or selected scene IDs
                  --report=<path.json>                Write structured JSON report
                  --markdown=<path.md>                Write formatted Markdown report
                  --baseline=<prev.json>              Compare against a prior JSON report
                  --regression-threshold=<percent>    Flag slower scenes beyond threshold (default 10)
                  --no-hud                            Hide windowed progress HUD overlay
                  --list                              List registered scene IDs and exit
                """;
    }
}
