package cloud.oruto.gpu.vulkan.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.render.gpu.*;
import cloud.oruto.scene.*;
import cloud.oruto.scene.tree.*;
import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.output.*;
import java.lang.foreign.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.gpu.vulkan.*;
import cloud.oruto.gpu.vulkan.internal.*;

/// Native export lifecycle and capability negotiation.
@NotNullByDefault
class VulkanSharedExportTest {
    /// Exercise the active adapter when available.
    @Test void export() {
        Assumptions.assumeTrue(new VulkanGpuHalProvider().isAvailable());
        try (var device = (VulkanDevice) VulkanGpuHal.createDefault()) {
            var cap = device.queryCapability(SharedTextureExportCapability.class);
            assertNotNull(cap);
            assertEquals(SharedTextureHandleKind.LINUX_DMA_BUF_FD, cap.handleKind());
            if (!cap.supportsSharedExport()) {
                assertThrows(UnsupportedOperationException.class, () ->
                        cap.createSharedRenderTarget(64, 64, GpuTextureFormat.BGRA8_UNORM, "Disabled"));
                return;
            }
            try (var renderer = new GpuRenderer(device);
                 var target = cap.createSharedRenderTarget(256, 160, GpuTextureFormat.BGRA8_UNORM, "Export")) {
                renderer.renderToSharedTarget(scene(256, 160, Color.WHITE), target, GpuRenderResources.EMPTY, null);
                var desc = target.descriptor();
                assertEquals(cap.handleKind(), desc.kind());
                assertTrue(desc.handleValue() >= 0);
                assertEquals(0x34325241, desc.nativeFormatCode());
                assertTrue(desc.rowStrideBytes() >= 1024);
                var pixels = MemorySegment.ofArray(new byte[160 * 1024]);
                device.readback(target.texture(), pixels, 1024);
                assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 3));
                assertEquals(-1, pixels.get(ValueLayout.JAVA_BYTE, 1024 * 40 + 163));
            }
            assertEquals(0, device.liveHandleCount());
        }
    }

    /// Transparent corners and overlapping translucent geometry.
    private static Scene scene(int w, int h, Color color) {
        var list = DisplayList.record(c -> {
            c.fillRoundedRect(RoundedRect.of(8, 8, w - 16, h - 16, 12), Brush.solid(color));
            c.fillCircle(40, 40, 28, Brush.solid(Color.argb8(0x804568ef)));
        });
        return Scene.of(w, new Size(w, h), 1, Color.TRANSPARENT, new DisplayListNode(1, Point.ZERO, list));
    }
}
