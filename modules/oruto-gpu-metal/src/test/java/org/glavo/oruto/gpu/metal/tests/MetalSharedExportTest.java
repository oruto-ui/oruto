package org.glavo.oruto.gpu.metal.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.spi.external.ExternalSharedFrame;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;
import java.lang.foreign.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.gpu.metal.*;
import org.glavo.oruto.gpu.metal.internal.*;

/// Native export lifecycle and capability negotiation.
@NotNullByDefault
class MetalSharedExportTest {
    /// Exercise the active adapter when available.
    @Test void export() {
        Assumptions.assumeTrue(new MetalGPUBackendProvider().isAvailable());
        try (var device = (MetalDevice) MetalGPUBackend.createDefault()) {
            var cap = device.queryCapability(SharedTextureExportCapability.class);
            assertNotNull(cap);
            var imports = device.queryCapability(org.glavo.oruto.spi.external.SharedTextureImportCapability.class);
            assertNotNull(imports);
            assertEquals(cap.supportsSharedExport(), imports.supportsSharedImport());
            assertEquals(SharedTextureHandleKind.MACOS_IOSURFACE_ID, cap.handleKind());
            if (!cap.supportsSharedExport()) {
                assertThrows(UnsupportedOperationException.class, () -> imports.importSharedTexture(
                        new SharedTextureDescriptor(cap.handleKind(), 1, 64, 64, GPUTextureFormat.BGRA8_UNORM, 0, 256)));
                assertThrows(UnsupportedOperationException.class, () ->
                        cap.createSharedRenderTarget(64, 64, GPUTextureFormat.BGRA8_UNORM, "Disabled"));
                return;
            }
            try (var renderer = new GPURenderer(device);
                 var target = cap.createSharedRenderTarget(256, 160, GPUTextureFormat.BGRA8_UNORM, "Export")) {
                renderer.renderToSharedTarget(scene(256, 160, Color.WHITE), target, GPURenderResources.EMPTY, null);
                var desc = target.descriptor();
                try (var imported = imports.importSharedTexture(desc)) {
                    assertEquals(desc, imported.descriptor());
                    assertEquals(256, imported.texture().width());
                    assertTrue((imported.texture().usageMask() & GPUTextureUsage.SAMPLED.mask()) != 0);
                }
                assertEquals(cap.handleKind(), desc.kind());
                assertTrue(desc.handleValue() >= 1);
                assertEquals(0x42475241, desc.nativeFormatCode());
                assertTrue(desc.rowStrideBytes() >= 1024);
                var pixels = MemorySegment.ofArray(new byte[160 * 1024]);
                var source = new GPUExternalSurface.SharedSurface(new ExternalSharedFrame(1, desc, true, null));
                var empty = GPURenderResources.EMPTY;
                var resources = new GPURenderResources(empty.images(), empty.glyphs(), empty.colors(), id -> source);
                var display = DisplayList.record(c -> c.drawExternalSurface(new ExternalSurfaceId(1), 1,
                        new Rect(0, 0, 256, 160)));
                var composite = Scene.of(2, new Size(256, 160), 1, Color.TRANSPARENT,
                        new DisplayListNode(1, Point.ZERO, display));
                try (var output = device.createTexture(SharedTextureExportCapability.renderDescriptor(
                        256, 160, GPUTextureFormat.BGRA8_UNORM, "Imported pixels"));
                     var receiver = new GPURenderer(device)) {
                    receiver.renderToTexture(composite, output, resources, null);
                    device.readback(output, pixels, 1024);
                }
                assertEquals(-1, pixels.get(ValueLayout.JAVA_INT_UNALIGNED, 100 * 1024 + 128 * 4));
                assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 3));
                assertEquals(-1, pixels.get(ValueLayout.JAVA_BYTE, 1024 * 40 + 163));
            }
            assertEquals(0, device.liveHandleCount());
        }
    }

    /// Pins FourCC order, Metal format and row alignment.
    @Test void layout() {
        assertEquals(new MetalIOSurfaceSpec(0x42475241, 80, 4, 32), MetalIOSurfaceSpec.of(5, GPUTextureFormat.BGRA8_UNORM));
        assertEquals(new MetalIOSurfaceSpec(0x52474241, 70, 4, 16), MetalIOSurfaceSpec.of(4, GPUTextureFormat.RGBA8_UNORM));
        assertEquals(new MetalIOSurfaceSpec(0x52476841, 115, 8, 48), MetalIOSurfaceSpec.of(5, GPUTextureFormat.RGBA16_FLOAT));
        assertThrows(UnsupportedOperationException.class, () -> MetalIOSurfaceSpec.of(1, GPUTextureFormat.R8_UNORM));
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
