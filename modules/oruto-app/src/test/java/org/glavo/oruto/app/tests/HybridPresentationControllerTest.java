package org.glavo.oruto.app.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.AppPresenter;
import org.glavo.oruto.app.HybridPresentationController;
import org.glavo.oruto.app.HybridPresentationPolicy;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.GPUSceneRendererProvider;
import org.glavo.oruto.scene.GPUSceneSession;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.SceneSurfacePresenter;
import org.glavo.oruto.scene.SoftwareRendererProvider;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.resource.RenderStats;
import org.glavo.oruto.scene.resource.SceneColorConfig;
import org.glavo.oruto.scene.resource.SceneExternalSurfaceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUBufferDescriptor;
import org.glavo.oruto.spi.gpu.GPUCapabilities;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUSwapchain;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PresentationFeedback;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies zero-GPU cold start, deterministic promotion triggers, anti-thrash hysteresis cooldown,
/// and clean adaptive GPU resource release on idle demotion and hibernation.
@NotNullByDefault
final class HybridPresentationControllerTest {
    /// Standard synthetic viewport size.
    private static final Size SIZE = new Size(200, 100);

    /// Builds a plain SDR 2D scene with no heavy triggers.
    private static Scene lightScene(long version) {
        var list = DisplayList.record(c -> c.fillRect(new Rect(0, 0, 40, 40), Brush.solid(Color.srgb(0.2f, 0.4f, 0.8f))));
        return Scene.of(version, SIZE, 1f, Color.BLACK, new DisplayListNode(1L, Point.ZERO, list));
    }

    /// Builds a scene containing an active external 3D/video surface.
    private static Scene external3DScene(long version) {
        var list = DisplayList.record(c ->
                c.drawExternalSurface(new ExternalSurfaceId(1L), 1L, new Rect(0, 0, 100, 100), ImageSampling.LINEAR, 1f));
        return Scene.of(version, SIZE, 1f, Color.BLACK, new DisplayListNode(1L, Point.ZERO, list));
    }

    /// Builds a scene containing wide-gamut content requiring a GPU swapchain.
    private static Scene wideGamutScene(long version) {
        var list = DisplayList.record(c ->
                c.fillRect(new Rect(0, 0, 50, 50), Brush.solid(Color.of(ColorSpace.DISPLAY_P3, 1.0f, 0.0f, 0.0f, 1.0f))));
        return Scene.of(version, SIZE, 1f, Color.BLACK, new DisplayListNode(1L, Point.ZERO, list));
    }

    /// Builds a scene whose optical glass panel exceeds the 25% viewport coverage threshold.
    private static Scene heavyGlassScene(long version) {
        var list = DisplayList.record(c ->
                c.drawOpticalGlass(RoundedRect.of(0, 0, 120, 80, 12), OpticalGlassSpec.frosted(24f, Color.srgb(1, 1, 1, 0.1f))));
        return Scene.of(version, SIZE, 1f, Color.BLACK, new DisplayListNode(1L, Point.ZERO, list));
    }

    /// Verifies `--backend=hybrid` and fluent builder wiring on {@link AppLaunchConfig}.
    @Test
    void launchConfigParsesHybridFlag() {
        var defaultCfg = AppLaunchConfig.of("Default", SIZE);
        assertEquals(HybridPresentationPolicy.DISABLED, defaultCfg.hybridPresentation());

        var cliCfg = AppLaunchConfig.builder("CLI", SIZE).parseArgs(new String[]{"--backend=hybrid"}).build();
        assertEquals("hybrid", cliCfg.backend());
        assertEquals(HybridPresentationPolicy.ADAPTIVE_HYBRID, cliCfg.hybridPresentation());

        var lazyCfg = AppLaunchConfig.builder("Lazy", SIZE)
                .hybridPresentation(HybridPresentationPolicy.LAZY_PROMOTE).build();
        assertEquals(HybridPresentationPolicy.LAZY_PROMOTE, lazyCfg.hybridPresentation());
    }

    /// Verifies cold startup invokes zero GPU backends and promotes cleanly on external 3D surface.
    @Test
    void coldStartInitializesZeroGPUsAndPromotesOn3DSurface() {
        var lazyLookups = new AtomicInteger();
        var gpuOpens = new AtomicInteger();
        var gpuCloses = new AtomicInteger();
        var cpuFrames = new AtomicInteger();
        var gpuFrames = new AtomicInteger();
        var clock = new AtomicLong(1_000_000_000L);
        var controller = new HybridPresentationController(
                HybridPresentationPolicy.ADAPTIVE_HYBRID, HybridPresentationController.Config.DEFAULT, clock::get);

        try (var host = new VirtualOutputHost();
             var surface = host.createWindow(new WindowDescriptor("Hybrid", SIZE, true, true))) {
            var presenter = new AppPresenter(surface, SceneRenderResources.EMPTY, 0L, controller,
                    () -> {
                        lazyLookups.incrementAndGet();
                        return List.of(new FakeGPUBackend());
                    },
                    fakeGPU(gpuOpens, gpuCloses, gpuFrames),
                    fakeCPU(cpuFrames, 1_000_000L));
            try (var session = new WindowHostSession(host, surface, new UIRuntime(), presenter,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                presenter.attach(session);

                // Cold startup must NOT touch GPU candidate supplier or open any GPU device.
                assertEquals(0, lazyLookups.get());
                assertEquals(0, gpuOpens.get());
                assertEquals("cpu", presenter.currentBackendId());
                assertFalse(presenter.isUsingGPU());
                assertTrue(presenter.activeBackendSummary().contains("hybrid:cpu"));

                // Plain light scene stays purely on CPU with zero GPU lookups.
                assertTrue(presenter.present(surface, lightScene(1L), (Rect) null));
                assertEquals(0, lazyLookups.get());
                assertEquals(0, gpuOpens.get());
                assertEquals("cpu", presenter.currentBackendId());

                // Scene with active 3D external surface promotes atomically after CPU frame completion.
                assertTrue(presenter.present(surface, external3DScene(2L), (Rect) null));
                assertEquals(1, lazyLookups.get());
                assertEquals(1, gpuOpens.get());
                assertTrue(presenter.isUsingGPU());
                assertEquals("mock-hybrid", presenter.currentBackendId());
                assertEquals(HybridPresentationController.Reason.ACTIVE_3D_SURFACE, presenter.currentBackendReason());

                // Next frame renders natively on GPU.
                assertTrue(presenter.present(surface, external3DScene(3L), (Rect) null));
                assertEquals(1, gpuFrames.get());

                // Idle demotion blocked before min dwell / cooldown.
                clock.addAndGet(5_000_000_000L);
                assertFalse(presenter.evaluateHybridIdleDemotion(lightScene(4L)));
                assertTrue(presenter.isUsingGPU());

                // Idle demotion succeeds after dwell + cooldown and releases GPU device.
                clock.addAndGet(30_000_000_000L);
                assertTrue(presenter.evaluateHybridIdleDemotion(lightScene(5L)));
                assertFalse(presenter.isUsingGPU());
                assertEquals("cpu", presenter.currentBackendId());
                assertEquals(1, gpuCloses.get());
                assertEquals(HybridPresentationController.Reason.IDLE_COOLDOWN_ELAPSED, presenter.currentBackendReason());
            }
        }
    }

    /// Verifies sustained >10 ms CPU frames promote after N=3 consecutive frames and hibernation demotes.
    @Test
    void promotesOnSustainedSlowCPUFramesAndDemotesOnHibernation() {
        var lazyLookups = new AtomicInteger();
        var gpuOpens = new AtomicInteger();
        var gpuCloses = new AtomicInteger();
        var cpuFrames = new AtomicInteger();
        var gpuFrames = new AtomicInteger();
        var clock = new AtomicLong(1_000_000_000L);
        var controller = new HybridPresentationController(
                HybridPresentationPolicy.ADAPTIVE_HYBRID, HybridPresentationController.Config.DEFAULT, clock::get);

        try (var host = new VirtualOutputHost();
             var surface = host.createWindow(new WindowDescriptor("SlowCPU", SIZE, true, true))) {
            var presenter = new AppPresenter(surface, SceneRenderResources.EMPTY, 0L, controller,
                    () -> {
                        lazyLookups.incrementAndGet();
                        return List.of(new FakeGPUBackend());
                    },
                    fakeGPU(gpuOpens, gpuCloses, gpuFrames),
                    fakeCPU(cpuFrames, 15_000_000L));
            try (var session = new WindowHostSession(host, surface, new UIRuntime(), presenter,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                presenter.attach(session);

                assertTrue(presenter.present(surface, lightScene(1L), (Rect) null));
                assertFalse(presenter.isUsingGPU());
                assertTrue(presenter.present(surface, lightScene(2L), (Rect) null));
                assertFalse(presenter.isUsingGPU());
                assertTrue(presenter.present(surface, lightScene(3L), (Rect) null));
                assertTrue(presenter.isUsingGPU());
                assertEquals(HybridPresentationController.Reason.SUSTAINED_SLOW_CPU_FRAMES,
                        presenter.currentBackendReason());

                presenter.hibernate();
                assertFalse(presenter.isUsingGPU());
                assertEquals("cpu", presenter.currentBackendId());
                assertEquals(1, gpuCloses.get());
                assertEquals(HybridPresentationController.Reason.HIBERNATED, presenter.currentBackendReason());
            }
        }
    }

    /// Verifies wide-gamut content, heavy glass coverage, and rolling anti-thrash rate limiting.
    @Test
    void triggersAndAntiThrashRateLimit() {
        var clock = new AtomicLong(0L);
        var cfg = new HybridPresentationController.Config(
                10_000_000L, 3, 0.25f, 512, 30_000_000_000L, 10_000_000_000L, 2);
        var ctrl = new HybridPresentationController(HybridPresentationPolicy.ADAPTIVE_HYBRID, cfg, clock::get);

        var d1 = ctrl.evaluateCPUFrame(wideGamutScene(1L), PresentationMetrics.EMPTY);
        assertEquals(HybridPresentationController.DecisionKind.PROMOTE_TO_GPU, d1.kind());
        assertEquals(HybridPresentationController.Reason.HDR_OR_WIDE_GAMUT, d1.reason());
        ctrl.onPromoted(d1.reason());
        ctrl.onDemoted(HybridPresentationController.Reason.HIBERNATED);

        clock.addAndGet(5_000_000_000L);
        var d2 = ctrl.evaluateCPUFrame(heavyGlassScene(2L), PresentationMetrics.EMPTY);
        assertEquals(HybridPresentationController.DecisionKind.PROMOTE_TO_GPU, d2.kind());
        assertEquals(HybridPresentationController.Reason.HEAVY_GLASS_COVERAGE, d2.reason());
        ctrl.onPromoted(d2.reason());
        ctrl.onDemoted(HybridPresentationController.Reason.HIBERNATED);

        // Third promotion within 60 seconds is suppressed by anti-thrash rate limit.
        clock.addAndGet(5_000_000_000L);
        var d3 = ctrl.evaluateCPUFrame(external3DScene(3L), PresentationMetrics.EMPTY);
        assertEquals(HybridPresentationController.DecisionKind.HOLD_CPU, d3.kind());
        assertEquals(HybridPresentationController.Reason.PROMOTION_RATE_LIMITED, d3.reason());

        // After the 60-second window expires, promotion is allowed again.
        clock.addAndGet(61_000_000_000L);
        var d4 = ctrl.evaluateCPUFrame(external3DScene(4L), PresentationMetrics.EMPTY);
        assertEquals(HybridPresentationController.DecisionKind.PROMOTE_TO_GPU, d4.kind());
    }

    /// Minimal fake GPU backend factory.
    @NotNullByDefault
    private static final class FakeGPUBackend implements GPUBackend {
        @Override public String backendId() { return "mock-hybrid"; }
        @Override public GPUDevice createDevice() { throw new UnsupportedOperationException(); }
    }

    /// Builds a fake GPU provider tracking opens, closes, and frames.
    private static GPUSceneRendererProvider fakeGPU(AtomicInteger opens, AtomicInteger closes, AtomicInteger frames) {
        return new GPUSceneRendererProvider() {
            @Override
            public GPUSceneSession openSession(Surface surface, GPUBackend factory, long atlasBudgetBytes,
                                               SubpixelLayout subpixel, GlyphHintingMode hinting) {
                opens.incrementAndGet();
                var caps = new GPUCapabilities(GPUBackendKind.MOCK, 4096, false, false, "Fake Hybrid GPU", false);
                var device = new GPUDevice() {
                    @Override public long deviceGeneration() { return 1L; }
                    @Override public QueueKey primaryQueue() { return new QueueKey(1L, 0); }
                    @Override public GPUCapabilities capabilities() { return caps; }
                    @Override public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) { throw new UnsupportedOperationException(); }
                    @Override public GPUTexture createTexture(GPUTextureDescriptor descriptor) { throw new UnsupportedOperationException(); }
                    @Override public GPUSwapchain createSwapchain(Surface target, int width, int height, FramePacingConfig pacing) {
                        throw new UnsupportedOperationException();
                    }
                    @Override public GPUCommandEncoder beginFrame() { throw new UnsupportedOperationException(); }
                    @Override public long submit(GPUCommandEncoder encoder) { return 0L; }
                    @Override public long completedFence() { return 0L; }
                    @Override public boolean isLost() { return false; }
                    @Override public void close() {}
                };
                var swapchain = new GPUSwapchain() {
                    @Override public int width() { return (int) SIZE.width(); }
                    @Override public int height() { return (int) SIZE.height(); }
                    @Override public GPUTextureFormat format() { return GPUTextureFormat.RGBA8_UNORM; }
                    @Override public void resize(int width, int height) {}
                    @Override public @Nullable GPUTexture acquireNextBackbuffer() { return null; }
                    @Override public PresentationFeedback present(long commitVersion) {
                        throw new UnsupportedOperationException();
                    }
                    @Override public void close() {}
                };
                return new GPUSceneSession() {
                    @Override public GPUDevice device() { return device; }
                    @Override public GPUSwapchain swapchain() { return swapchain; }
                    @Override public void configureText(SubpixelLayout layout, GlyphHintingMode h) {}
                    @Override public void configureColor(SceneColorConfig colorConfig) {}
                    @Override public boolean renderToSwapchain(Scene scene, @Nullable EvaluatedPose pose,
                                                               @Nullable Rect damage, long presentationId,
                                                               SceneRenderResources resources,
                                                               @Nullable SceneExternalSurfaceResolver external) {
                        frames.incrementAndGet();
                        return true;
                    }
                    @Override public void close() { closes.incrementAndGet(); }
                };
            }
        };
    }

    /// Builds a fake CPU provider reporting a fixed raster duration in nanoseconds.
    private static SoftwareRendererProvider fakeCPU(AtomicInteger frames, long rasterNanos) {
        return new SoftwareRendererProvider() {
            @Override
            public void renderToBuffer(Scene scene, SceneRenderResources resources, java.lang.foreign.MemorySegment dst,
                                       int width, int height, int strideBytes) {}

            @Override
            public SceneSurfacePresenter createSurfacePresenter(SceneRenderResources resources) {
                return new SceneSurfacePresenter() {
                    @Override
                    public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                           @Nullable DamageRegion damage) {
                        frames.incrementAndGet();
                        return true;
                    }

                    @Override
                    public RenderStats lastRenderStats() {
                        return new RenderStats(1, 1, 1, rasterNanos, 0L, 0L, 0L, 1);
                    }

                    @Override
                    public void hibernate() {}
                };
            }
        };
    }
}
