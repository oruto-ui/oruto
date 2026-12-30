package org.glavo.oruto.gpu.d3d11.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import org.glavo.oruto.gpu.d3d11.internal.D3D11Device;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PresentationFeedback;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises the real flip queue on an invisible, non-activating window.
@NotNullByDefault
class D3D11SwapchainAndWin32Test {
    /// Many clip passes read the current flip buffer without allocating a texture per draw.
    @Test void repeatedBackdropReadsAndResize() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        int usage = GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask();
        var descriptor = new GPUTextureDescriptor(16, 16, GPUTextureFormat.BGRA8_UNORM, usage, "Clip");
        try (var host = new Win32PlatformHost();
             var window = host.createWindow(new WindowDescriptor("WARP", new Size(16, 16), false, false));
             var device = (D3D11Device) D3D11GPUBackend.createWarp();
             var chain = device.createSwapchain(window, 16, 16, FramePacingConfig.DEFAULT);
             var target = device.createTexture(descriptor);
             var fallback = device.createTexture(descriptor);
             var instances = device.createBuffer(new GPUBufferDescriptor(64, GPUBufferUsage.INSTANCE.mask(), true, "Clip"))) {
            var viewport = new GPUViewport(0, 0, 16, 16);
            instances.upload(MemorySegment.ofArray(new float[] {
                    0, 0, 16, 16, 0, 0, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0}), 0, 0, 64);
            int baseline = device.liveHandleCount();
            for (int version = 1; version <= 12; version++) {
                var back = Objects.requireNonNull(chain.acquireNextBackbuffer());
                assertNotEquals(0, back.usageMask() & GPUTextureUsage.SAMPLED.mask());
                try (var frame = device.beginFrame()) {
                    for (GPUTexture src : java.util.List.of(back, fallback)) {
                        // Encoder-owned scratch is excluded from caller-owned resources.
                        for (int x = 0; x < 16; x++) {
                            frame.beginRenderPass(src, GPULoadOp.clear(Color.srgb8(96 + x, 128, 192, 255)), viewport);
                            frame.endRenderPass();
                            frame.beginRenderPass(target, x == 0 ? GPULoadOp.clear(Color.BLACK) : GPULoadOp.load(), viewport);
                            frame.setScissor(x, 0, 1, 16);
                            frame.drawInstanced(GPUPipelineKind.LAYER_COMPOSITE, GPUBlendState.SRC, instances, 0, 1, 64,
                                    src, GPUFilterMode.LINEAR, null, GPUFilterMode.LINEAR, 0, 0, 0, 0);
                            frame.endRenderPass();
                            assertEquals(baseline, device.liveHandleCount());
                        }
                        var output = new byte[16 * 16 * 4];
                        Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class))
                                .readback(target, MemorySegment.ofArray(output), 64);
                        for (int x = 0; x < 16; x++) assertEquals(96 + x, output[4 * x + 2] & 255, 1);
                    }
                    device.submit(frame);
                }
                assertEquals(baseline, device.liveHandleCount());
                chain.present(version);
                device.completedFence();
            }
            chain.resize(32, 32);
            assertEquals(baseline, device.liveHandleCount());
        }
    }

    /// Resizes between submissions, retires every private allocation and resumes.
    @Test void resizeAndHibernate() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var tracker = new ResourceLifecycleTracker();
        var cards = DisplayList.record(c -> c.fillCircle(50, 50, 33, Brush.solid(Color.BLACK)));
        try (var host = new Win32PlatformHost();
             var window = host.createWindow(new WindowDescriptor("WARP", new Size(200, 100), false, false));
             var device = D3D11GPUBackend.createWarp();
             var renderer = new GPURenderer(device, tracker);
             var chain = device.createSwapchain(window, 200, 100, FramePacingConfig.DEFAULT)) {
            for (int frame = 1; frame <= 4; frame++) {
                if (frame == 2) chain.resize(256, 128);
                assertEquals(frame == 1 ? 200 : 256, chain.width());
                assertEquals(frame == 1 ? 100 : 128, chain.height());
                var scene = Scene.of(frame, new Size(chain.width(), chain.height()), 1, Color.WHITE,
                        new DisplayListNode(1, Point.ZERO, cards));
                @Nullable PresentationFeedback feedback = renderer.renderToSwapchain(scene, chain, GPURenderResources.EMPTY, null);
                assertNotNull(feedback);
                assertEquals(frame, feedback.commitVersion());
                assertTrue(((D3D11Device) device).liveHandleCount() > 2);
                if (frame == 3) {
                    long start = System.nanoTime();
                    while (device.completedFence() < frame && System.nanoTime() - start < 5_000_000_000L) {
                        Thread.onSpinWait();
                    }
                    assertEquals(frame, device.completedFence());
                    renderer.hibernate();
                    assertEquals(0, tracker.activeResourceCount());
                    assertEquals(2, ((D3D11Device) device).liveHandleCount());
                }
            }
        }
    }
}
