package org.glavo.oruto.gpu.vulkan.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.spi.external.ExternalSharedFrame;
import org.glavo.oruto.spi.external.SharedTextureImportCapability;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;
import java.lang.foreign.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.gpu.vulkan.*;
import org.glavo.oruto.gpu.vulkan.internal.*;

/// Native export lifecycle and capability negotiation.
@NotNullByDefault
class VulkanSharedExportTest {
    /// Exercise the active adapter when available.
    @Test void export() {
        Assumptions.assumeTrue(new VulkanGPUBackendProvider().isAvailable());
        try (var device = (VulkanDevice) VulkanGPUBackend.createDefault()) {
            var cap = device.queryCapability(SharedTextureExportCapability.class);
            assertNotNull(cap);
            var imports = device.queryCapability(SharedTextureImportCapability.class);
            assertNotNull(imports);
            assertEquals(SharedTextureHandleKind.LINUX_DMA_BUF_FD, cap.handleKind());
            assertEquals(cap.handleKind(), imports.handleKind());
            // Import-only adapters must reject invalid descriptors before consuming a file descriptor.
            var invalid = new SharedTextureDescriptor(cap.handleKind(), -1, 64, 64,
                    GPUTextureFormat.BGRA8_UNORM, 0x34325241, 256);
            if (imports.supportsSharedImport()) {
                assertThrows(IllegalArgumentException.class, () -> imports.importSharedTexture(invalid));
            } else {
                assertThrows(UnsupportedOperationException.class, () -> imports.importSharedTexture(invalid));
            }
            if (!cap.supportsSharedExport()) {
                assertThrows(UnsupportedOperationException.class, () ->
                        cap.createSharedRenderTarget(64, 64, GPUTextureFormat.BGRA8_UNORM, "Disabled"));
            } else {
                verifyExport(device, cap, imports);
            }
            assertEquals(0, device.liveHandleCount());
        }
    }

    /// Checks the exported descriptor even when the device cannot import it back.
    private static void verifyExport(VulkanDevice device, SharedTextureExportCapability cap,
                                     SharedTextureImportCapability imports) {
        try (var renderer = new GPURenderer(device);
             var target = cap.createSharedRenderTarget(256, 160, GPUTextureFormat.BGRA8_UNORM, "Export")) {
            renderer.renderToSharedTarget(scene(256, 160, Color.WHITE), target, GPURenderResources.EMPTY, null);
            var desc = target.descriptor();
            assertEquals(cap.handleKind(), desc.kind());
            assertTrue(desc.handleValue() >= 0);
            assertEquals(0x34325241, desc.nativeFormatCode());
            assertTrue(desc.rowStrideBytes() >= 1024);
            if (imports.supportsSharedImport()) {
                try (var imported = imports.importSharedTexture(desc)) {
                    assertEquals(desc, imported.descriptor());
                    assertEquals(256, imported.texture().width());
                    assertTrue((imported.texture().usageMask() & GPUTextureUsage.SAMPLED.mask()) != 0);
                }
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
