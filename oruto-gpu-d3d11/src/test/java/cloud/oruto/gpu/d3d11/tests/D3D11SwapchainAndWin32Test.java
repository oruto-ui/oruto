package cloud.oruto.gpu.d3d11.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.gpu.d3d11.D3D11GpuHal;
import cloud.oruto.gpu.d3d11.internal.D3D11Device;
import cloud.oruto.platform.win32.Win32PlatformHost;
import cloud.oruto.render.gpu.*;
import cloud.oruto.scene.*;
import cloud.oruto.scene.tree.*;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.FramePacingConfig;
import cloud.oruto.spi.surface.PresentationFeedback;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises the real flip queue on an invisible, non-activating window.
@NotNullByDefault
class D3D11SwapchainAndWin32Test {
    /// Resizes between submissions, retires every private allocation and resumes.
    @Test void resizeAndHibernate() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var tracker = new ResourceLifecycleTracker();
        var cards = DisplayList.record(c -> c.fillCircle(50, 50, 33, Brush.solid(Color.BLACK)));
        try (var host = new Win32PlatformHost();
             var window = host.createWindow(new WindowDescriptor("WARP", new Size(200, 100), false, false));
             var device = D3D11GpuHal.createWarp();
             var renderer = new GpuRenderer(device, tracker);
             var chain = device.createSwapchain(window, 200, 100, FramePacingConfig.DEFAULT)) {
            for (int frame = 1; frame <= 4; frame++) {
                if (frame == 2) chain.resize(256, 128);
                assertEquals(frame == 1 ? 200 : 256, chain.width());
                assertEquals(frame == 1 ? 100 : 128, chain.height());
                var scene = Scene.of(frame, new Size(chain.width(), chain.height()), 1, Color.WHITE,
                        new DisplayListNode(1, Point.ZERO, cards));
                @Nullable PresentationFeedback feedback = renderer.renderToSwapchain(scene, chain, GpuRenderResources.EMPTY, null);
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
