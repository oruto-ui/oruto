package org.glavo.oruto.gpu.vulkan.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.gpu.vulkan.VulkanGPUBackend;
import org.glavo.oruto.gpu.vulkan.internal.VulkanDevice;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises a resizable, hidden HWND without taking the user's focus.
@NotNullByDefault
class VulkanSwapchainAndWin32Test {
    /// Win32 requires swapchain and native client extents to agree even for hidden windows.
    @Test void resizeAndHibernate() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        Assumptions.assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0);
        var tracker = new ResourceLifecycleTracker();
        var cards = DisplayList.record(c -> c.fillCircle(50, 50, 33, Brush.solid(Color.BLACK)));
        var anchor = new PopupAnchor(Rect.EMPTY, Point.ZERO, PopupFlipRule.NONE);
        try (var host = new Win32PlatformHost();
             var owner = host.createWindow(new WindowDescriptor("Vulkan", new Size(320, 200), false, false));
             var window = owner.createPopup(anchor, new Size(200, 100));
             var device = (VulkanDevice) VulkanGPUBackend.createDefault()) {
            float scale = owner.metrics().scaleFactor();
            var size = window.metrics().physicalSize();
            try (var renderer = new GPURenderer(device, tracker);
                 var chain = device.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT)) {
                int baseline = device.liveHandleCount();
                for (int frame = 1; frame <= 4; frame++) {
                    if (frame == 2) {
                        window.reposition(anchor, new Size(256 / scale, 128 / scale));
                        chain.resize(256, 128);
                        assertEquals(256, chain.width());
                        assertEquals(128, chain.height());
                    }
                    var scene = Scene.of(frame, new Size(chain.width(), chain.height()), 1, Color.WHITE,
                            new DisplayListNode(1, Point.ZERO, cards));
                    @Nullable var feedback = renderer.renderToSwapchain(scene, chain, GPURenderResources.EMPTY, null);
                    assertNotNull(feedback);
                    assertEquals(frame, feedback.commitVersion());
                    assertEquals(0, feedback.droppedFrameCount());
                    assertTrue(device.liveHandleCount() > baseline);
                    if (frame == 3) {
                        long start = System.nanoTime();
                        while (device.completedFence() < frame && System.nanoTime() - start < 5_000_000_000L) {
                            Thread.onSpinWait();
                        }
                        assertEquals(frame, device.completedFence());
                        renderer.hibernate();
                        assertEquals(0, tracker.activeResourceCount());
                        assertEquals(baseline, device.liveHandleCount());
                    }
                }
            }
            assertEquals(0, device.liveHandleCount());
        }
    }
}
