package org.glavo.oruto.app.tests;

import org.glavo.oruto.app.AppPresenter;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.font.SVGGlyphRenderer;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.gpu.web.WebGPUDevice;
import org.glavo.oruto.gpu.web.WebGPUTransport;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.GPUSceneRendererProvider;
import org.glavo.oruto.scene.GPUSceneSession;
import org.glavo.oruto.scene.SceneSurfacePresenter;
import org.glavo.oruto.scene.SoftwareRendererProvider;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.resource.SceneColorConfig;
import org.glavo.oruto.scene.resource.SceneExternalSurfaceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUDeviceLostException;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUSwapchain;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.PresentationFeedback;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies ServiceLoader discovery and all renderer-availability modes for {@link AppPresenter}.
@NotNullByDefault
public final class AppRendererDiscoveryTest {
    /// Shared synthetic viewport.
    private static final Size SIZE = new Size(32, 24);

    /// Builds a minimal blank scene.
    private static Scene blankScene() {
        return Scene.of(1L, SIZE, 1f, Color.BLACK, new DisplayListNode(1L, Point.ZERO, DisplayList.EMPTY));
    }

    /// Missing both GPU and software providers fails fast with a clear diagnostic message.
    @Test
    void missingBothProvidersFailsClearly() {
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("None", SIZE, true, true))) {
            var error = assertThrows(IllegalStateException.class,
                    () -> new AppPresenter(window, SceneRenderResources.EMPTY, null, 0, List.of(), null, null));
            assertTrue(error.getMessage().contains("oruto-render-cpu"));
            assertTrue(error.getMessage().contains("oruto-render-gpu"));
        }
    }

    /// CPU-only deployment presents cleanly even when GPU candidates are supplied.
    @Test
    void cpuOnlyModeIgnoresGPUCandidates() {
        var cpuCalls = new AtomicInteger();
        SoftwareRendererProvider cpuProvider = stubCPU(cpuCalls);
        GPUBackend unusedGpu = new StubGPUBackend("unused");
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("CpuOnly", SIZE, true, true));
             var presenter = new AppPresenter(window, SceneRenderResources.EMPTY, null, 0,
                     List.of(unusedGpu), null, cpuProvider)) {
            assertTrue(presenter.present(window, blankScene(), (Rect) null));
            assertEquals("cpu", presenter.currentBackendId());
            assertFalse(presenter.isUsingGPU());
            assertEquals(1, cpuCalls.get());
        }
    }

    /// GPU-only deployment presents through the GPU provider without any software rasterizer.
    @Test
    void gpuOnlyModePresentsWithoutCPURenderer() {
        var gpuFrames = new AtomicInteger();
        GPUSceneRendererProvider gpuProvider = stubGPU(gpuFrames, false);
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("GpuOnly", SIZE, true, true));
             var presenter = new AppPresenter(window, SceneRenderResources.EMPTY, null, 0,
                     List.of(new StubGPUBackend("webgpu")), gpuProvider, null)) {
            assertTrue(presenter.present(window, blankScene(), (Rect) null));
            assertTrue(presenter.isUsingGPU());
            assertEquals("webgpu", presenter.currentBackendId());
            assertEquals(1, gpuFrames.get());
        }
    }

    /// Dual-provider deployment falls back cleanly to CPU when GPU submission fails.
    @Test
    void dualProviderFallsBackToCPUOnGPUFailure() {
        var gpuFrames = new AtomicInteger();
        var cpuFrames = new AtomicInteger();
        GPUSceneRendererProvider failingGpu = stubGPU(gpuFrames, true);
        SoftwareRendererProvider cpuProvider = stubCPU(cpuFrames);
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Fallback", SIZE, true, true));
             var presenter = new AppPresenter(window, SceneRenderResources.EMPTY, null, 0,
                     List.of(new StubGPUBackend("webgpu")), failingGpu, cpuProvider)) {
            assertTrue(presenter.present(window, blankScene(), (Rect) null));
            assertEquals("cpu", presenter.currentBackendId());
            assertFalse(presenter.isUsingGPU());
            assertEquals(1, gpuFrames.get());
            assertEquals(1, cpuFrames.get());
        }
    }

    /// Confirms optional OpenType SVG glyph renderer auto-activates when oruto-svg is present.
    @Test
    void discoversOptionalSVGGlyphRenderer() {
        assertNotNull(SVGGlyphRenderer.createDefault(),
                "Expected optional org.glavo.oruto.svg renderer to activate when oruto-svg is on the module path");
    }

    /// Builds a minimal software renderer provider counting presented frames.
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

    /// Builds a stub GPU scene renderer provider using an in-memory WebGPU device double.
    private static GPUSceneRendererProvider stubGPU(AtomicInteger frames, boolean throwLost) {
        return (window, factory, atlasBudgetBytes, subpixel, hinting) -> {
            var transport = new StubTransport(window);
            var device = new WebGPUDevice(transport, 1024, GPUTextureFormat.BGRA8_UNORM, 0,
                    GPUBackendKind.WEBGPU, "Browser WebGPU");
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
                    if (throwLost) throw new GPUDeviceLostException("Simulated GPU loss");
                    return true;
                }
                @Override
                public void close() {
                    if (closed.compareAndSet(false, true)) device.close();
                }
            };
        };
    }

    /// Minimal HAL double that never touches native APIs.
    @NotNullByDefault
    private record StubGPUBackend(String backendId) implements GPUBackend {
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
}
