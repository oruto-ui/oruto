package cloud.oruto.gpu.d3d11.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.gpu.d3d11.D3D11GpuHal;
import cloud.oruto.gpu.d3d11.internal.D3D11Device;
import cloud.oruto.platform.win32.Win32PlatformHost;
import cloud.oruto.render.gpu.*;
import cloud.oruto.scene.*;
import cloud.oruto.scene.tree.*;
import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.FramePacingConfig;
import cloud.oruto.spi.surface.PresentationFeedback;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Validates the packaged pipeline and retained WARP swapchain.
@NotNullByDefault
class D3D11OptimizationTest {
    /// Includes native submission, presentation and fence recycling in the allocation budget.
    @Test void retainedFrame() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var size = new Size(32, 32);
        var fill = DisplayList.record(c -> c.fillRect(new Rect(0, 0, 32, 32), Brush.solid(Color.WHITE)));
        var white = Scene.of(1, size, 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, fill));
        var black = Scene.of(2, size, 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, DisplayList.EMPTY));
        var damage = new Rect(0, 0, 8, 8);
        try (var host = new Win32PlatformHost();
             var window = host.createWindow(new WindowDescriptor("WARP", size, false, false));
             var device = (D3D11Device) D3D11GpuHal.createWarp();
             var chain = device.createSwapchain(window, 32, 32, FramePacingConfig.DEFAULT);
             var renderer = new GpuRenderer(device)) {
            assertEquals(0, D3D11Device.runtimeCompilations());
            renderer.renderToSwapchain(white, chain, GpuRenderResources.EMPTY, null);
            assertTrue(chain.retainsPreviousFrame());
            var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            for (int i = 0; i < 20; i++) renderer.renderToSwapchain(black, chain, GpuRenderResources.EMPTY, damage);
            long start = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < 100; i++) renderer.renderToSwapchain(black, chain, GpuRenderResources.EMPTY, damage);
            long bytes = bean.getCurrentThreadAllocatedBytes() - start;
            assertTrue(bytes >= 0 && bytes < 819200, "Allocated " + bytes);
            var pixels = new byte[4096];
            var back = Objects.requireNonNull(chain.acquireNextBackbuffer());
            Objects.requireNonNull(device.queryCapability(GpuReadbackCapability.class))
                    .readback(back, MemorySegment.ofArray(pixels), 128);
            chain.present(3);
            for (int y = 0; y < 32; y++) {
                for (int x = 0; x < 32; x++) assertEquals(x < 8 && y < 8 ? 0 : 255, pixels[y * 128 + x * 4] & 255);
            }
        }
    }

    /// Moving mask creation past an interior draw must preserve the original backdrop.
    @Test void lateMaskMatchesImmediateIsolation() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        int usage = GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.COPY_SRC.mask();
        try (var device = D3D11GpuHal.createWarp();
             var target = device.createTexture(new GpuTextureDescriptor(64, 64, GpuTextureFormat.BGRA8_UNORM, usage, "Card"));
             var renderer = new GpuRenderer(device)) {
            var read = Objects.requireNonNull(device.queryCapability(GpuReadbackCapability.class));
            byte[] reference = new byte[64 * 64 * 4];
            byte[] actual = new byte[reference.length];
            for (boolean force : new boolean[]{true, false}) {
                var tape = DisplayList.record(c -> c.withClip(RoundedRect.of(0, 0, 64, 64, 12), d -> {
                    if (force) d.fillRect(new Rect(0, 0, 4, 4), Brush.solid(Color.TRANSPARENT));
                    d.fillRect(new Rect(14, 14, 30, 30), Brush.solid(Color.WHITE));
                    d.fillRect(new Rect(0, 0, 30, 30), Brush.solid(Color.argb8(0x80ff0000)));
                }));
                var scene = Scene.of(1, new Size(64, 64), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, tape));
                renderer.renderToTexture(scene, target, GpuRenderResources.EMPTY, null);
                read.readback(target, MemorySegment.ofArray(force ? reference : actual), 256);
            }
            assertArrayEquals(reference, actual);
            assertEquals(0, actual[2]);
            assertEquals(255, actual[4 * (40 * 64 + 40)] & 255);
        }
    }
}
