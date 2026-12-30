package org.glavo.oruto.app.tests;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.AppPresenter;
import org.glavo.oruto.app.GPUSwitchResult;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.gpu.web.WebGPUDevice;
import org.glavo.oruto.gpu.web.WebGPUTransport;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.GPUSceneRendererProvider;
import org.glavo.oruto.scene.GPUSceneSession;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SceneSurfacePresenter;
import org.glavo.oruto.scene.SoftwareRendererProvider;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.resource.SceneColorConfig;
import org.glavo.oruto.scene.resource.SceneExternalSurfaceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUAdapterInfo;
import org.glavo.oruto.spi.gpu.GPUAdapterKind;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUBackendProvider;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUBufferDescriptor;
import org.glavo.oruto.spi.gpu.GPUCapabilities;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUDeviceLostException;
import org.glavo.oruto.spi.gpu.GPUSwapchain;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.PresentationFeedback;
import org.glavo.oruto.spi.surface.PresentationSurfaceResetCapability;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Deterministic offline tests for runtime GPU backend and physical adapter switching.
@NotNullByDefault
public final class RuntimeGPUSwitchingTest {
    /// Shared synthetic viewport size.
    private static final Size SIZE = new Size(64, 48);
    /// Integrated GPU descriptor under `"mock-gpu"`.
    private static final GPUAdapterInfo IGPU = new GPUAdapterInfo(
            "mock-gpu", GPUBackendKind.MOCK, 0, "Mock iGPU",
            0x8086, 0x0001, GPUAdapterKind.INTEGRATED, 1L << 29, "mock-drv", true);
    /// Discrete GPU descriptor under `"mock-gpu"`.
    private static final GPUAdapterInfo DGPU = new GPUAdapterInfo(
            "mock-gpu", GPUBackendKind.MOCK, 1, "Mock dGPU",
            0x10DE, 0x0002, GPUAdapterKind.DISCRETE, 1L << 32, "mock-drv", false);
    /// Failing adapter descriptor used to verify atomic rollback.
    private static final GPUAdapterInfo BROKEN_GPU = new GPUAdapterInfo(
            "mock-gpu", GPUBackendKind.MOCK, 2, "Mock Broken GPU",
            0x1002, 0x0003, GPUAdapterKind.DISCRETE, 0L, "mock-drv", false);

    /// Builds a minimal blank scene.
    private static Scene blankScene() {
        return Scene.of(1L, SIZE, 1f, Color.BLACK, new DisplayListNode(1L, Point.ZERO, DisplayList.EMPTY));
    }

    /// Same-backend iGPU <-> dGPU switch resets surface, retires old generation, and treats repeats as no-ops.
    @Test
    void sameBackendIntegratedToDiscreteSwitchAndNoOp() {
        var resets = new AtomicInteger();
        var opens = new ArrayList<Integer>();
        var closes = new AtomicInteger();
        var gpuFrames = new AtomicInteger();
        var cpuFrames = new AtomicInteger();
        var generation = new AtomicLong(10L);
        var activeAdapterIndex = new AtomicInteger(-1);
        var gpuProvider = stubGPU(opens, closes, gpuFrames, generation, activeAdapterIndex,
                new AtomicBoolean(false), new AtomicBoolean(false));
        var cpuProvider = stubCPU(cpuFrames);

        try (var host = new VirtualOutputHost();
             var base = host.createWindow(new WindowDescriptor("Switch", SIZE, true, true))) {
            var surface = new ResettableSurface(base, resets);
            var presenter = new AppPresenter(surface, SceneRenderResources.EMPTY, null, 0,
                    List.of(new MockGPUBackend(0)), gpuProvider, cpuProvider);
            try (var session = new WindowHostSession(host, surface, new UIRuntime(), presenter,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                presenter.attach(session);
                assertTrue(presenter.present(surface, blankScene(), (Rect) null));
                assertEquals("mock-gpu", presenter.currentBackendId());
                assertEquals(0, presenter.currentAdapter().adapterIndex());
                assertEquals("Mock iGPU", presenter.currentAdapter().name());
                assertEquals(List.of(0), opens);
                int initialResets = resets.get();

                // Switch to discrete adapter under the exact same backend ID.
                GPUSwitchResult switched = presenter.switchGPU(new MockGPUBackend(1), DGPU);
                assertTrue(switched.switched());
                assertEquals("mock-gpu", switched.activeBackendId());
                assertEquals(1, switched.activeAdapter().adapterIndex());
                assertEquals("Mock dGPU", switched.activeAdapter().name());
                assertEquals(1, closes.get());
                assertTrue(resets.get() > initialResets);
                assertEquals(List.of(0, 1), opens);
                assertEquals(1, activeAdapterIndex.get());

                // Repeat switch to adapter 1 must be a no-op with zero teardown.
                int resetsBeforeRepeat = resets.get();
                GPUSwitchResult repeat = presenter.switchGPU(new MockGPUBackend(1), DGPU);
                assertFalse(repeat.switched());
                assertNull(repeat.message());
                assertEquals(1, closes.get());
                assertEquals(resetsBeforeRepeat, resets.get());
                assertEquals(List.of(0, 1), opens);
                assertEquals(0, cpuFrames.get());
            }
        }
    }

    /// GPU -> CPU -> GPU round-trip re-arms automatic FallbackSurfacePresenter recovery on future device loss.
    @Test
    void gpuCpuRoundTripReArmsFallbackRecovery() {
        var resets = new AtomicInteger();
        var opens = new ArrayList<Integer>();
        var closes = new AtomicInteger();
        var gpuFrames = new AtomicInteger();
        var cpuFrames = new AtomicInteger();
        var generation = new AtomicLong(1L);
        var activeAdapterIndex = new AtomicInteger(-1);
        var throwOnPresent = new AtomicBoolean(false);
        var gpuProvider = stubGPU(opens, closes, gpuFrames, generation, activeAdapterIndex,
                new AtomicBoolean(false), throwOnPresent);
        var cpuProvider = stubCPU(cpuFrames);

        try (var host = new VirtualOutputHost();
             var base = host.createWindow(new WindowDescriptor("RoundTrip", SIZE, true, true));
             var surface = new ResettableSurface(base, resets);
             var presenter = new AppPresenter(surface, SceneRenderResources.EMPTY,
                     null, 0, List.of(new MockGPUBackend(0)), gpuProvider, cpuProvider)) {
            assertTrue(presenter.present(surface, blankScene(), (Rect) null));
            assertTrue(presenter.isUsingGPU());

            // Switch to CPU.
            GPUSwitchResult toCPU = presenter.switchToCPU();
            assertTrue(toCPU.switched());
            assertEquals("cpu", toCPU.activeBackendId());
            assertNull(toCPU.activeAdapter());
            assertFalse(presenter.isUsingGPU());
            assertEquals(1, closes.get());
            assertTrue(presenter.present(surface, blankScene(), (Rect) null));
            assertEquals(1, cpuFrames.get());

            // Switch back to GPU adapter 1.
            GPUSwitchResult backToGPU = presenter.switchGPU(new MockGPUBackend(1), DGPU);
            assertTrue(backToGPU.switched());
            assertTrue(presenter.isUsingGPU());
            assertEquals(1, presenter.currentAdapter().adapterIndex());

            // Trigger GPUDeviceLostException on the next frame; fallback must catch it and recover to CPU.
            throwOnPresent.set(true);
            assertTrue(presenter.present(surface, blankScene(), (Rect) null));
            assertFalse(presenter.isUsingGPU());
            assertEquals("cpu", presenter.currentBackendId());
            assertNull(presenter.currentAdapter());
            assertEquals(2, cpuFrames.get());
        }
    }

    /// Failing target adapter rolls back atomically to the previously active adapter.
    @Test
    void failedSwitchRollsBackToPreviousAdapter() {
        var resets = new AtomicInteger();
        var opens = new ArrayList<Integer>();
        var closes = new AtomicInteger();
        var gpuFrames = new AtomicInteger();
        var cpuFrames = new AtomicInteger();
        var generation = new AtomicLong(1L);
        var activeAdapterIndex = new AtomicInteger(-1);
        var failAdapter2 = new AtomicBoolean(true);
        var gpuProvider = stubGPU(opens, closes, gpuFrames, generation, activeAdapterIndex,
                failAdapter2, new AtomicBoolean(false));
        var cpuProvider = stubCPU(cpuFrames);

        try (var host = new VirtualOutputHost();
             var base = host.createWindow(new WindowDescriptor("Rollback", SIZE, true, true));
             var surface = new ResettableSurface(base, resets);
             var presenter = new AppPresenter(surface, SceneRenderResources.EMPTY,
                     null, 0, List.of(new MockGPUBackend(0)), gpuProvider, cpuProvider)) {
            assertTrue(presenter.present(surface, blankScene(), (Rect) null));
            assertEquals(0, presenter.currentAdapter().adapterIndex());

            GPUSwitchResult failed = presenter.switchGPU(new MockGPUBackend(2), BROKEN_GPU);
            assertFalse(failed.switched());
            assertNotNull(failed.message());
            assertTrue(presenter.isUsingGPU());
            assertEquals("mock-gpu", presenter.currentBackendId());
            assertEquals(0, presenter.currentAdapter().adapterIndex());
            assertEquals(0, activeAdapterIndex.get());

            // Subsequent frames continue presenting smoothly on restored adapter 0.
            assertTrue(presenter.present(surface, blankScene(), (Rect) null));
            assertEquals(2, gpuFrames.get());
            assertEquals(0, cpuFrames.get());
        }
    }

    /// Multi-window switch updates primary and secondary windows together and propagates to new windows.
    @Test
    void multiWindowSwitchSynchronizesAndPropagatesToNewWindows() {
        var openedAdapters = new ArrayList<Integer>();
        MockGPUBackendProvider.enable(openedAdapters);
        try (var host = new VirtualOutputHost();
             var session = OrutoApp.attach(host, AppLaunchConfig.builder("Primary", SIZE).backend("auto").build(),
                     ctx -> BoxWidget.create().size(64, 48))) {
            var context = session.context();
            var secondary = context.openWindow(new WindowDescriptor("Secondary", SIZE, true, true),
                    w -> BoxWidget.create().size(64, 48));
            session.commitAll();
            assertTrue(secondary.isOpen());

            var adapters = context.enumerateGPUAdapters().stream()
                    .filter(a -> "mock-gpu".equals(a.backendId()))
                    .toList();
            assertEquals(List.of(0, 1, 2), adapters.stream().map(GPUAdapterInfo::adapterIndex).toList());

            // Switch both live windows to integrated adapter 0.
            GPUSwitchResult toIGPU = context.switchGPU(IGPU);
            assertTrue(toIGPU.switched());
            assertEquals("mock-gpu", context.activeBackendId().peek());
            assertEquals(0, context.activeGPUAdapter().peek().adapterIndex());
            assertEquals(List.of(0, 0), openedAdapters);

            // Switch both live windows to discrete adapter 1.
            openedAdapters.clear();
            GPUSwitchResult toDGPU = context.switchGPU(DGPU);
            assertTrue(toDGPU.switched());
            assertEquals(1, context.activeGPUAdapter().peek().adapterIndex());
            assertEquals(List.of(1, 1), openedAdapters);

            // A newly opened third window must inherit adapter 1 automatically.
            openedAdapters.clear();
            var third = context.openWindow(new WindowDescriptor("Third", SIZE, true, true),
                    w -> BoxWidget.create().size(64, 48));
            session.commitAll();
            assertTrue(third.isOpen());
            assertEquals(List.of(1), openedAdapters);

            // Switching to CPU updates all three windows together.
            GPUSwitchResult toCPU = context.switchToCPU();
            assertTrue(toCPU.switched());
            assertEquals("cpu", context.activeBackendId().peek());
            assertNull(context.activeGPUAdapter().peek());
        } finally {
            MockGPUBackendProvider.disable();
        }
    }

    /// Shrinkable GPU-only profile rejects switchToCPU without disturbing the active GPU.
    @Test
    void missingCPUProviderRejectsSwitchWithoutDisturbingGPU() {
        var resets = new AtomicInteger();
        var opens = new ArrayList<Integer>();
        var closes = new AtomicInteger();
        var gpuFrames = new AtomicInteger();
        var generation = new AtomicLong(1L);
        var activeAdapterIndex = new AtomicInteger(-1);
        var gpuProvider = stubGPU(opens, closes, gpuFrames, generation, activeAdapterIndex,
                new AtomicBoolean(false), new AtomicBoolean(false));

        try (var host = new VirtualOutputHost();
             var base = host.createWindow(new WindowDescriptor("GPUOnly", SIZE, true, true));
             var surface = new ResettableSurface(base, resets);
             var presenter = new AppPresenter(surface, SceneRenderResources.EMPTY,
                     null, 0, List.of(new MockGPUBackend(0)), gpuProvider, null)) {
            assertTrue(presenter.present(surface, blankScene(), (Rect) null));
            assertTrue(presenter.isUsingGPU());

            GPUSwitchResult rejected = presenter.switchToCPU();
            assertFalse(rejected.switched());
            assertNotNull(rejected.message());
            assertTrue(rejected.message().contains("oruto-render-cpu"));
            assertTrue(presenter.isUsingGPU());
            assertEquals(0, closes.get());
            assertEquals("mock-gpu", presenter.currentBackendId());
        }
    }

    /// Builds a software renderer provider double counting presented frames.
    private static SoftwareRendererProvider stubCPU(AtomicInteger calls) {
        return new SoftwareRendererProvider() {
            @Override
            public SceneSurfacePresenter createSurfacePresenter(SceneRenderResources resources) {
                return (surface, scene, pose, damage) -> {
                    calls.incrementAndGet();
                    return true;
                };
            }

            @Override
            public void renderToBuffer(Scene scene, SceneRenderResources resources,
                                       MemorySegment rgbaBuffer, int width, int height, int strideBytes) {
                calls.incrementAndGet();
            }
        };
    }

    /// Builds a GPU scene renderer provider double tracking opens, closes, adapter indices, and loss injection.
    private static GPUSceneRendererProvider stubGPU(List<Integer> opens, AtomicInteger closes,
                                                    AtomicInteger frames, AtomicLong generation,
                                                    AtomicInteger activeAdapterIndex,
                                                    AtomicBoolean failAdapter2,
                                                    AtomicBoolean throwOnPresent) {
        return (window, factory, atlasBudgetBytes, subpixel, hinting) -> {
            int idx = Math.max(0, factory.adapterIndex());
            if (failAdapter2.get() && idx == 2) {
                throw new GPUDeviceLostException("Simulated broken adapter");
            }
            opens.add(idx);
            activeAdapterIndex.set(idx);
            long gen = generation.incrementAndGet();
            var info = idx == 0 ? IGPU : idx == 1 ? DGPU : BROKEN_GPU;
            var transport = new StubTransport(window);
            var rawDevice = new WebGPUDevice(transport, 1024, GPUTextureFormat.BGRA8_UNORM, 0,
                    GPUBackendKind.MOCK, info.name());
            var device = new WrappedDevice(rawDevice, gen, info.name());
            var swapchain = new StubSwapchain();
            var closed = new AtomicBoolean();
            return new GPUSceneSession() {
                @Override public GPUDevice device() { return device; }
                @Override public GPUSwapchain swapchain() { return swapchain; }
                @Override public void configureText(SubpixelLayout layout, GlyphHintingMode h) {}
                @Override public void configureColor(SceneColorConfig config) {}
                @Override
                public boolean renderToSwapchain(Scene scene, @Nullable EvaluatedPose pose,
                                                 @Nullable Rect logicalDamage, long presentationId,
                                                 SceneRenderResources resources,
                                                 SceneExternalSurfaceResolver externals) {
                    frames.incrementAndGet();
                    if (throwOnPresent.get()) throw new GPUDeviceLostException("Simulated runtime device loss");
                    return true;
                }
                @Override
                public void close() {
                    if (closed.compareAndSet(false, true)) {
                        closes.incrementAndGet();
                        device.close();
                    }
                }
            };
        };
    }

    /// ServiceLoader-registered mock provider disabled by default so other tests are unaffected.
    @NotNullByDefault
    public static final class MockGPUBackendProvider implements GPUBackendProvider {
        /// Whether this mock provider advertises itself during {@link RuntimeGPUSwitchingTest}.
        private static final AtomicBoolean ENABLED = new AtomicBoolean(false);
        /// Records adapter indices opened via {@link #create(int)}.
        private static final AtomicReference<@Nullable List<Integer>> OPENED = new AtomicReference<>();

        /// Enables the mock provider for one test block.
        static void enable(List<Integer> openedAdapters) {
            OPENED.set(openedAdapters);
            ENABLED.set(true);
        }

        /// Disables the mock provider and clears recorded state.
        static void disable() {
            ENABLED.set(false);
            OPENED.set(null);
        }

        @Override public String id() { return "mock-gpu"; }
        @Override public GPUBackendKind kind() { return GPUBackendKind.MOCK; }
        @Override public int priority() { return 10_000; }
        @Override public boolean isAvailable() { return ENABLED.get(); }
        @Override public boolean isAvailable(NativeSurfaceKind surface) { return ENABLED.get(); }
        @Override public @Unmodifiable List<GPUAdapterInfo> enumerateAdapters(NativeSurfaceKind surface) {
            return ENABLED.get() ? List.of(IGPU, DGPU, BROKEN_GPU) : List.of();
        }
        @Override public GPUBackend create() { return create(0); }
        @Override public GPUBackend create(int adapterIndex) {
            return new RecordingMockGPUBackend(adapterIndex);
        }

        /// Mock backend creating in-memory WebGPU devices tagged with the selected adapter name.
        @NotNullByDefault
        private record RecordingMockGPUBackend(int adapterIndex) implements GPUBackend {
            @Override public String backendId() { return "mock-gpu"; }
            @Override public GPUDevice createDevice() {
                throw new UnsupportedOperationException("Surface required");
            }
            @Override public GPUDevice createDevice(Surface target) {
                @Nullable var log = OPENED.get();
                if (log != null) log.add(adapterIndex);
                if (adapterIndex == 2) throw new GPUDeviceLostException("Simulated broken adapter");
                var info = adapterIndex == 1 ? DGPU : IGPU;
                var device = new WebGPUDevice(new StubTransport(target), 4096,
                        GPUTextureFormat.BGRA8_UNORM, 0, GPUBackendKind.MOCK, info.name());
                return new WrappedDevice(device, adapterIndex + 1L, info.name());
            }
        }
    }

    /// Minimal mock backend factory carrying a pinned adapter index.
    @NotNullByDefault
    private record MockGPUBackend(int adapterIndex) implements GPUBackend {
        @Override public String backendId() { return "mock-gpu"; }
        @Override public GPUDevice createDevice() { throw new UnsupportedOperationException(); }
    }

    /// Minimal in-memory WebGPU transport satisfying {@link WebGPUDevice}.
    @NotNullByDefault
    private record StubTransport(Surface surface) implements WebGPUTransport {
        @Override public boolean acquire(WebGPUDevice device) { return true; }
        @Override public void send(WebGPUDevice device, long fence, byte @Unmodifiable [] packet) {
            device.complete(fence);
        }
        @Override public void release(WebGPUDevice device) {}
    }

    /// Wrapper supplying deterministic {@link #deviceGeneration()} and adapter metadata.
    @NotNullByDefault
    private static final class WrappedDevice implements GPUDevice {
        /// Underlying in-memory device.
        private final GPUDevice delegate;
        /// Deterministic generation ID.
        private final long generation;
        /// Adapter capabilities snapshot.
        private final GPUCapabilities caps;

        WrappedDevice(GPUDevice delegate, long generation, String adapterName) {
            this.delegate = delegate;
            this.generation = generation;
            var base = delegate.capabilities();
            this.caps = new GPUCapabilities(base.backendKind(), base.maxTextureDimension(),
                    base.supportsDualSourceBlending(), base.supportsLinearRenderTargets(),
                    adapterName, base.supports3DDepthPass());
        }

        @Override public long deviceGeneration() { return generation; }
        @Override public QueueKey primaryQueue() { return delegate.primaryQueue(); }
        @Override public GPUCapabilities capabilities() { return caps; }
        @Override public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) { return delegate.createBuffer(descriptor); }
        @Override public GPUTexture createTexture(GPUTextureDescriptor descriptor) { return delegate.createTexture(descriptor); }
        @Override public GPUSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
            return delegate.createSwapchain(surface, width, height, pacing);
        }
        @Override public GPUCommandEncoder beginFrame() { return delegate.beginFrame(); }
        @Override public long submit(GPUCommandEncoder encoder) { return delegate.submit(encoder); }
        @Override public long completedFence() { return delegate.completedFence(); }
        @Override public boolean isLost() { return delegate.isLost(); }
        @Override public void close() { delegate.close(); }
    }

    /// Minimal swapchain double sized to {@link #SIZE}.
    @NotNullByDefault
    private static final class StubSwapchain implements GPUSwapchain {
        @Override public int width() { return (int) SIZE.width(); }
        @Override public int height() { return (int) SIZE.height(); }
        @Override public GPUTextureFormat format() { return GPUTextureFormat.BGRA8_UNORM; }
        @Override public void resize(int width, int height) {}
        @Override public @Nullable GPUTexture acquireNextBackbuffer() { return null; }
        @Override public PresentationFeedback present(long commitVersion) {
            throw new UnsupportedOperationException();
        }
        @Override public void close() {}
    }

    /// Surface wrapper counting {@link PresentationSurfaceResetCapability#resetPresentationSurface()} calls.
    @NotNullByDefault
    private static final class ResettableSurface implements WindowSurface, PresentationSurfaceResetCapability {
        /// Underlying virtual surface.
        private final WindowSurface delegate;
        /// Counter incremented on every reset.
        private final AtomicInteger resets;

        ResettableSurface(WindowSurface delegate, AtomicInteger resets) {
            this.delegate = delegate;
            this.resets = resets;
        }

        @Override public boolean resetPresentationSurface() {
            resets.incrementAndGet();
            return true;
        }
        @Override public void setEventListener(@Nullable SurfaceEventListener listener) {
            delegate.setEventListener(listener);
        }
        @Override public long surfaceGeneration() { return delegate.surfaceGeneration(); }
        @Override public SurfaceLifecycleState lifecycleState() { return delegate.lifecycleState(); }
        @Override public void setFramePacing(FramePacingConfig config) { delegate.setFramePacing(config); }
        @Override public void close() { delegate.close(); }
        @Override public void setTitle(String title) { delegate.setTitle(title); }
        @Override public void setVisible(boolean visible) { delegate.setVisible(visible); }
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
            return delegate.createPopup(anchor, logicalSize);
        }
        @Override public long surfaceId() { return delegate.surfaceId(); }
        @Override public SurfaceMetrics metrics() { return delegate.metrics(); }
        @Override public void requestWakeup() { delegate.requestWakeup(); }
        @Override public boolean supportsIndependentPresentation() { return delegate.supportsIndependentPresentation(); }
        @Override public boolean supportsIndependentSoftwarePresentation() {
            return delegate.supportsIndependentSoftwarePresentation();
        }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            if (type == PresentationSurfaceResetCapability.class) return type.cast(this);
            return delegate.queryCapability(type);
        }
    }
}
