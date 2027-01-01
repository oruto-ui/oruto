package org.glavo.oruto.example.benchmark;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;
import org.glavo.oruto.app.AppAssets;
import org.glavo.oruto.app.AppPresenter;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.example.benchmark.scenes.BenchmarkScene;
import org.glavo.oruto.example.benchmark.scenes.BenchmarkSceneContext;
import org.glavo.oruto.example.common.ExampleFonts;
import org.glavo.oruto.example.common.ExampleLocales;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.gpu.GPUAdapterInfo;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Orchestrates warmup, deterministic stepping, metrics collection, and idle audits
/// across both headless {@link VirtualOutputHost} runs and live windowed backends.
@NotNullByDefault
public final class BenchmarkRunner {
    /// Target idle audit dwell duration in nanoseconds (500 ms).
    private static final long IDLE_AUDIT_NANOS = 500_000_000L;
    /// Fixed simulation step per frame (16.6667 ms) for deterministic animations.
    private static final long FIXED_STEP_NANOS = 16_666_667L;
    /// Minimum interval between windowed progress HUD text updates.
    private static final long HUD_UPDATE_INTERVAL_NANOS = 250_000_000L;

    /// Static utility namespace only.
    private BenchmarkRunner() {}

    /// Runs the selected scenes headlessly via {@link VirtualOutputHost} and {@link CPUSurfacePresenter}.
    public static BenchmarkReport runHeadless(BenchmarkConfig config, List<BenchmarkScene> scenes) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(scenes, "scenes");
        long[] virtualClock = {1_000_000_000L};
        var tracker = new ResourceLifecycleTracker();
        try (var host = new VirtualOutputHost(() -> virtualClock[0], config.scale());
             var assets = new AppAssets(tracker, host.queryCapability(SystemFontProvider.class));
             var fonts = ExampleFonts.sharing(assets)) {
            var window = host.createWindow(new WindowDescriptor("Oruto Benchmark", config.size(), true, true));
            var cpu = new CPUSurfacePresenter(assets.renderResources(), 1);
            var instrumented = new BenchmarkInstrumentingPresenter(SurfacePresenter.of(cpu));
            var runtime = new UIRuntime();
            try (var session = new WindowHostSession(host, window, runtime, instrumented,
                    tracker, RenderThreadingMode.INLINE)) {
                var baseEnv = baseEnvironment(fonts, config);
                var results = new ArrayList<BenchmarkReport.SceneResult>(scenes.size());
                var cx = new BenchmarkSceneContext(config.size(), config.scale(), assets, BenchmarkScene.DEFAULT_SEED);

                for (var scene : scenes) {
                    results.add(runSingleSceneHeadless(scene, cx, config, host, session, instrumented, baseEnv, virtualClock));
                }
                var envInfo = new BenchmarkReport.EnvironmentInfo(
                        System.getProperty("java.version", "unknown"),
                        System.getProperty("os.name", "unknown"),
                        System.getProperty("os.arch", "unknown"),
                        "headless",
                        "cpu",
                        "CPURenderer",
                        Math.round(config.size().width()),
                        Math.round(config.size().height()),
                        config.scale(),
                        config.pacing().id(),
                        config.warmupFrames(),
                        config.measureFrames(),
                        Instant.now().toString());
                return BenchmarkReport.create(envInfo, results);
            }
        }
    }

    /// Executes one benchmark scene synchronously on a headless {@link VirtualOutputHost}.
    private static BenchmarkReport.SceneResult runSingleSceneHeadless(
            BenchmarkScene scene,
            BenchmarkSceneContext cx,
            BenchmarkConfig config,
            VirtualOutputHost host,
            WindowHostSession session,
            BenchmarkInstrumentingPresenter instrumented,
            Environment baseEnv,
            long[] virtualClock) {
        @Nullable String error = null;
        int explicitCommits = 0;
        long measureStartWall = 0L;
        long measureEndWall = 0L;
        try {
            WidgetSpec spec = scene.build(cx);
            Widget root = spec.materialize();
            session.mount(root, baseEnv);
            // Initial mount commit (unmeasured).
            instrumented.beginScene(Math.max(16, config.measureFrames()), false, session.runtime().commitVersion());
            session.commit();
            host.drainPending();

            if (scene.isIdleAudit()) {
                // Settle one extra drain before starting the idle audit window.
                host.drainPending();
                long beforeCommitVersion = session.runtime().commitVersion();
                instrumented.beginScene(16, true, beforeCommitVersion);
                measureStartWall = System.nanoTime();
                // Advance virtual clock across the 500 ms dwell window without triggering any mutations.
                for (int i = 0; i < 10; i++) {
                    virtualClock[0] += IDLE_AUDIT_NANOS / 10;
                    host.drainPending();
                    session.onPaintRequested();
                }
                measureEndWall = System.nanoTime();
                explicitCommits = (int) Math.max(0L, session.runtime().commitVersion() - beforeCommitVersion);
            } else {
                int frameIndex = 1;
                // Unmeasured warmup phase.
                for (int w = 0; w < config.warmupFrames(); w++) {
                    virtualClock[0] += FIXED_STEP_NANOS;
                    scene.step(frameIndex++, virtualClock[0]);
                    host.drainPending();
                    session.onPaintRequested();
                }

                // Measured phase.
                long beforeCommitVersion = session.runtime().commitVersion();
                instrumented.beginScene(config.measureFrames(), true, beforeCommitVersion);
                measureStartWall = System.nanoTime();
                for (int m = 0; m < config.measureFrames(); m++) {
                    virtualClock[0] += FIXED_STEP_NANOS;
                    long frameStart = System.nanoTime();
                    scene.step(frameIndex++, virtualClock[0]);
                    host.drainPending();
                    long commitStart = System.nanoTime();
                    long vBefore = session.runtime().commitVersion();
                    session.onPaintRequested();
                    long vAfter = session.runtime().commitVersion();
                    long commitElapsed = System.nanoTime() - commitStart;
                    if (vAfter > vBefore) {
                        explicitCommits += (int) (vAfter - vBefore);
                        instrumented.recordCommit(commitElapsed, true);
                    }
                    long frameElapsed = System.nanoTime() - frameStart;
                    instrumented.recordWallFrame(frameElapsed);
                    if (config.pacing() == BenchmarkConfig.PacingMode.VSYNC) {
                        long sleep = FIXED_STEP_NANOS - frameElapsed;
                        if (sleep > 0L) LockSupport.parkNanos(sleep);
                    }
                }
                measureEndWall = System.nanoTime();
            }
            @Nullable Throwable runtimeFailure = session.runtime().lastFailure();
            if (runtimeFailure != null) {
                error = runtimeFailure.getClass().getSimpleName() + ": " + runtimeFailure.getMessage();
            }
        } catch (RuntimeException | Error ex) {
            error = ex.getClass().getSimpleName() + ": " + ex.getMessage();
        } finally {
            scene.reset();
        }
        double wallMs = Math.max(0.0, (measureEndWall - measureStartWall) / 1_000_000.0);
        return instrumented.finishScene(scene, explicitCommits, wallMs, error);
    }

    /// Runs the selected scenes interactively on a real window, keeps the OS responsive,
    /// prints reports on completion, and mounts {@link BenchmarkSummaryView}.
    public static void runWindowed(PlatformHost host, BenchmarkConfig config, List<BenchmarkScene> scenes,
                                   @Nullable BenchmarkReport baseline) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(scenes, "scenes");

        var tracker = new ResourceLifecycleTracker();
        try (var assets = new AppAssets(tracker, host.queryCapability(SystemFontProvider.class));
             var fonts = ExampleFonts.sharing(assets)) {
            var window = host.createWindow(new WindowDescriptor("Oruto Benchmark Suite", config.size(), true, true));
            boolean hasNative = window.queryCapability(NativeHandleCapability.class) != null;
            String[] requestedBackend = {config.backend()};
            @Nullable GPUBackend initialGpu = OrutoApp.selectGPU(requestedBackend[0], hasNative);
            var appPresenter = new AppPresenter(window, assets, initialGpu, null, 32L << 20);
            var instrumented = new BenchmarkInstrumentingPresenter(appPresenter);
            var runtime = new UIRuntime();
            try (appPresenter;
                 var session = new WindowHostSession(host, window, runtime, instrumented,
                         tracker, RenderThreadingMode.INLINE)) {
                appPresenter.attach(session);
                session.setCloseHandler(host.eventLoop()::requestExit);
                session.setBackgroundColor(Color.argb8(0xFF0B1120));
                window.setVisible(true);
                var baseEnv = baseEnvironment(fonts, config);

                var state = new WindowedController(
                        host, window, session, appPresenter, instrumented, assets, baseEnv, config, scenes, baseline);
                state.startRun();
                host.eventLoop().runLoop();
            }
        }
    }

    /// Builds the shared dark-theme environment with bundled fonts.
    private static Environment baseEnvironment(ExampleFonts fonts, BenchmarkConfig config) {
        var locale = ExampleLocales.resolveTag("en");
        return Theme.dynamic(Signal.of(Themes.dark())).environment()
                .with(TextWidget.FONTS, fonts.chain(locale))
                .with(Environment.FONT_MANAGER, fonts.manager())
                .with(Environment.LOCALE, locale)
                .with(Environment.TEXT_DIRECTION, ExampleLocales.textDirectionFor(locale))
                .with(Environment.WRITING_MODE, ExampleLocales.writingModeFor(locale));
    }

    /// Event-loop-friendly state machine advancing one benchmark frame per posted turn.
    @NotNullByDefault
    private static final class WindowedController {
        private final PlatformHost host;
        private final WindowSurface window;
        private final WindowHostSession session;
        private final AppPresenter appPresenter;
        private final BenchmarkInstrumentingPresenter instrumented;
        private final AppAssets assets;
        private final Environment baseEnv;
        private final BenchmarkConfig config;
        private final List<BenchmarkScene> scenes;
        private final @Nullable BenchmarkReport baseline;
        private final Signal<String> hudText = Signal.of("");
        private final List<BenchmarkReport.SceneResult> results = new ArrayList<>();

        private int sceneIndex;
        private int frameInScene;
        private int simFrame;
        private boolean warmingUp;
        private boolean idleDwelling;
        private long sceneStartNanos;
        private long idleEndNanos;
        private long lastHudUpdateNanos;
        private int explicitCommits;
        private long beforeCommitVersion;
        private long simTimeNanos;
        private boolean finished;
        private @Nullable BenchmarkScene activeScene;
        private @Nullable String sceneError;

        WindowedController(PlatformHost host, WindowSurface window, WindowHostSession session,
                           AppPresenter appPresenter, BenchmarkInstrumentingPresenter instrumented,
                           AppAssets assets, Environment baseEnv, BenchmarkConfig config,
                           List<BenchmarkScene> scenes, @Nullable BenchmarkReport baseline) {
            this.host = host;
            this.window = window;
            this.session = session;
            this.appPresenter = appPresenter;
            this.instrumented = instrumented;
            this.assets = assets;
            this.baseEnv = baseEnv;
            this.config = config;
            this.scenes = scenes;
            this.baseline = baseline;
        }

        void startRun() {
            results.clear();
            sceneIndex = 0;
            finished = false;
            beginNextScene();
        }

        private void beginNextScene() {
            if (sceneIndex >= scenes.size()) {
                finishAll();
                return;
            }
            var scene = scenes.get(sceneIndex);
            activeScene = scene;
            frameInScene = 0;
            simFrame = 1;
            explicitCommits = 0;
            sceneError = null;
            warmingUp = !scene.isIdleAudit() && config.warmupFrames() > 0;
            idleDwelling = false;
            simTimeNanos = host.nanoTime();
            lastHudUpdateNanos = 0L;

            try {
                var size = window.metrics().logicalSize();
                var cx = new BenchmarkSceneContext(
                        size.width() >= 64f && size.height() >= 64f ? size : config.size(),
                        window.metrics().scaleFactor(),
                        assets,
                        BenchmarkScene.DEFAULT_SEED);
                WidgetSpec sceneSpec = scene.build(cx);
                WidgetSpec rootSpec = config.showHud() ? Stack.of(sceneSpec, buildHudBadge()) : sceneSpec;
                session.mount(rootSpec.materialize(), baseEnv);
                instrumented.beginScene(Math.max(16, config.measureFrames()), false, session.runtime().commitVersion());
                session.commit();
                updateHud(scene, 0.0, 0.0);
                if (scene.isIdleAudit()) {
                    idleDwelling = true;
                    beforeCommitVersion = session.runtime().commitVersion();
                    instrumented.beginScene(16, true, beforeCommitVersion);
                    sceneStartNanos = System.nanoTime();
                    idleEndNanos = sceneStartNanos + IDLE_AUDIT_NANOS;
                } else if (!warmingUp) {
                    beforeCommitVersion = session.runtime().commitVersion();
                    instrumented.beginScene(config.measureFrames(), true, beforeCommitVersion);
                    sceneStartNanos = System.nanoTime();
                }
            } catch (RuntimeException | Error ex) {
                sceneError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
                completeCurrentScene();
                return;
            }
            host.eventLoop().post(this::tick);
        }

        private void tick() {
            if (finished || activeScene == null) return;
            var scene = activeScene;
            try {
                if (idleDwelling) {
                    long now = System.nanoTime();
                    if (now >= idleEndNanos) {
                        explicitCommits = (int) Math.max(0L, session.runtime().commitVersion() - beforeCommitVersion);
                        completeCurrentScene();
                        return;
                    }
                    LockSupport.parkNanos(Math.min(16_000_000L, idleEndNanos - now));
                    host.eventLoop().post(this::tick);
                    return;
                }

                long frameStart = System.nanoTime();
                simTimeNanos += FIXED_STEP_NANOS;
                scene.step(simFrame++, simTimeNanos);
                long vBefore = session.runtime().commitVersion();
                long commitStart = System.nanoTime();
                session.onPaintRequested();
                long commitElapsed = System.nanoTime() - commitStart;
                long vAfter = session.runtime().commitVersion();
                long frameElapsed = System.nanoTime() - frameStart;

                if (warmingUp) {
                    frameInScene++;
                    if (frameInScene >= config.warmupFrames()) {
                        warmingUp = false;
                        frameInScene = 0;
                        beforeCommitVersion = session.runtime().commitVersion();
                        instrumented.beginScene(config.measureFrames(), true, beforeCommitVersion);
                        sceneStartNanos = System.nanoTime();
                    }
                } else {
                    if (vAfter > vBefore) {
                        explicitCommits += (int) (vAfter - vBefore);
                        instrumented.recordCommit(commitElapsed, true);
                    }
                    instrumented.recordWallFrame(frameElapsed);
                    frameInScene++;
                    if (config.showHud() && (frameStart - lastHudUpdateNanos >= HUD_UPDATE_INTERVAL_NANOS)) {
                        lastHudUpdateNanos = frameStart;
                        updateHud(scene, instrumented.liveFps(), instrumented.liveDirtyTilePercent());
                    }
                    long elapsedMs = (System.nanoTime() - sceneStartNanos) / 1_000_000L;
                    if (frameInScene >= config.measureFrames() && elapsedMs >= config.sceneDurationMs()) {
                        completeCurrentScene();
                        return;
                    }
                }

                if (config.pacing() == BenchmarkConfig.PacingMode.VSYNC) {
                    long sleep = FIXED_STEP_NANOS - frameElapsed;
                    if (sleep > 0L) LockSupport.parkNanos(sleep);
                }
                host.eventLoop().post(this::tick);
            } catch (RuntimeException | Error ex) {
                sceneError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
                completeCurrentScene();
            }
        }

        private void completeCurrentScene() {
            var scene = Objects.requireNonNull(activeScene);
            double wallMs = Math.max(0.0, (System.nanoTime() - sceneStartNanos) / 1_000_000.0);
            if (sceneError == null && session.runtime().lastFailure() != null) {
                var f = session.runtime().lastFailure();
                sceneError = f.getClass().getSimpleName() + ": " + f.getMessage();
            }
            var result = instrumented.finishScene(scene, explicitCommits, wallMs, sceneError);
            results.add(result);
            scene.reset();
            activeScene = null;
            sceneIndex++;
            host.eventLoop().post(this::beginNextScene);
        }

        private void finishAll() {
            finished = true;
            @Nullable GPUAdapterInfo adapter = appPresenter.activeAdapter().peek();
            String backendId = appPresenter.activeBackendId().peek();
            String adapterName = adapter != null ? adapter.name() : appPresenter.activeBackendLabel().peek();
            var size = window.metrics().logicalSize();
            var envInfo = new BenchmarkReport.EnvironmentInfo(
                    System.getProperty("java.version", "unknown"),
                    System.getProperty("os.name", "unknown"),
                    System.getProperty("os.arch", "unknown"),
                    host.name(),
                    backendId,
                    adapterName,
                    Math.round(size.width()),
                    Math.round(size.height()),
                    window.metrics().scaleFactor(),
                    config.pacing().id(),
                    config.warmupFrames(),
                    config.measureFrames(),
                    Instant.now().toString());
            var report = BenchmarkReport.create(envInfo, results);
            @Nullable List<BenchmarkReport.SceneDiff> diffs = baseline != null
                    ? report.diffAgainst(baseline, config.regressionThresholdPercent()) : null;
            String markdown = report.toMarkdown(diffs);
            System.out.println(markdown);
            try {
                OrutoBenchmarkMain.writeReportsIfConfigured(config, report, markdown);
            } catch (java.io.IOException ex) {
                System.err.println("Failed to write benchmark report: " + ex.getMessage());
            }

            boolean isCpu = "cpu".equalsIgnoreCase(backendId);
            String switchLabel = isCpu ? "Switch to GPU & Re-run" : "Switch to CPU & Re-run";
            var summary = new BenchmarkSummaryView(
                    report,
                    diffs,
                    this::startRun,
                    () -> toggleBackendAndRerun(isCpu),
                    () -> copyMarkdown(markdown),
                    switchLabel);
            session.mount(summary.materialize(), baseEnv);
            session.commit();
        }

        private void toggleBackendAndRerun(boolean currentlyCpu) {
            if (currentlyCpu) {
                boolean hasNative = window.queryCapability(NativeHandleCapability.class) != null;
                @Nullable GPUBackend nextGpu = OrutoApp.selectGPU("auto", hasNative);
                if (nextGpu != null) {
                    session.runOnPresentBarrier(() -> appPresenter.switchGPU(nextGpu, null));
                }
            } else {
                session.runOnPresentBarrier(appPresenter::switchToCPU);
            }
            startRun();
        }

        private void copyMarkdown(String markdown) {
            @Nullable var clipboard = host.queryCapability(ClipboardCapability.class);
            if (clipboard != null) {
                clipboard.write(DataTransfer.ofText(markdown));
            }
        }

        private WidgetSpec buildHudBadge() {
            return Box.of(
                    Box.of(Text.of(hudText).fontSize(12f).color(Color.WHITE))
                            .padding(10f, 5f)
                            .cornerRadius(6f)
                            .background(Color.argb8(0xCC0F172A))
            ).padding(12f, 12f);
        }

        private void updateHud(BenchmarkScene scene, double fps, double dirtyPercent) {
            hudText.set(String.format(Locale.ROOT, "Scene %d/%d: %s · %.0f FPS · %.1f%% dirty",
                    sceneIndex + 1, scenes.size(), scene.id(), fps, dirtyPercent));
        }
    }
}
