package cloud.oruto.gpu.metal.tests;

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
import cloud.oruto.gpu.metal.*;
import cloud.oruto.gpu.metal.internal.*;

/// Native export lifecycle and capability negotiation.
@NotNullByDefault
class MetalSharedExportTest {
    /// Exercise the active adapter when available.
    @Test void export() {
        Assumptions.assumeTrue(new MetalGpuHalProvider().isAvailable());
        try (var device = (MetalDevice) MetalGpuHal.createDefault()) {
            var cap = device.queryCapability(SharedTextureExportCapability.class);
            assertNotNull(cap);
            assertEquals(SharedTextureHandleKind.MACOS_IOSURFACE_ID, cap.handleKind());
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
                assertTrue(desc.handleValue() >= 1);
                assertEquals(0x42475241, desc.nativeFormatCode());
                assertTrue(desc.rowStrideBytes() >= 1024);
                var pixels = MemorySegment.ofArray(new byte[160 * 1024]);
                device.readback(target.texture(), pixels, 1024);
                assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 3));
                assertEquals(-1, pixels.get(ValueLayout.JAVA_BYTE, 1024 * 40 + 163));
            }
            assertEquals(0, device.liveHandleCount());
        }
    }

    /// Pins FourCC order, Metal format and row alignment.
    @Test void layout() {
        assertEquals(new MetalIoSurfaceSpec(0x42475241, 80, 4, 32), MetalIoSurfaceSpec.of(5, GpuTextureFormat.BGRA8_UNORM));
        assertEquals(new MetalIoSurfaceSpec(0x52474241, 70, 4, 16), MetalIoSurfaceSpec.of(4, GpuTextureFormat.RGBA8_UNORM));
        assertEquals(new MetalIoSurfaceSpec(0x52476841, 115, 8, 48), MetalIoSurfaceSpec.of(5, GpuTextureFormat.RGBA16_FLOAT));
        assertThrows(UnsupportedOperationException.class, () -> MetalIoSurfaceSpec.of(1, GpuTextureFormat.R8_UNORM));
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
