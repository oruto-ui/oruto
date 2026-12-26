package org.glavo.oruto.gpu.d3d11.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;
import org.glavo.oruto.spi.external.*;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import java.util.concurrent.atomic.AtomicInteger;
import java.lang.foreign.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.gpu.d3d11.internal.D3D11Device;

/// Cross-device DXGI interoperation.
@NotNullByDefault
class D3D11SharedImportTest {
    /// Verify exact typed UNORM storage on the receiving device.
    @Test void share() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var a = new D3D11Device(true); var b = new D3D11Device(true)) {
            var cap = a.queryCapability(SharedTextureExportCapability.class);
            assertNotNull(cap);
            Assumptions.assumeTrue(cap.supportsSharedExport());
            try (var renderer = new GpuRenderer(a);
                 var target = cap.createSharedRenderTarget(256, 160, GpuTextureFormat.BGRA8_UNORM, "Test")) {
                renderer.renderToSharedTarget(scene(256, 160, Color.WHITE), target, GpuRenderResources.EMPTY, null);
                assertEquals(SharedTextureHandleKind.DXGI_SHARED_HANDLE, target.descriptor().kind());
                assertEquals(87, target.descriptor().nativeFormatCode());
                assertNotEquals(0, target.descriptor().handleValue());
                compare(a, b, target, target.descriptor().handleValue());
            }
            assertEquals(0, a.liveHandleCount());
            assertEquals(0, b.liveHandleCount());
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

    /// Verifies sampled composition plus an opaque UI overlay on the receiving device.
    private static void compare(D3D11Device writer, D3D11Device reader, SharedRenderTarget target, long handle) {
        var desc = target.descriptor();
        var release = new AtomicInteger();
        var frame = new ExternalSharedFrame(1, desc, true, release::incrementAndGet);
        var source = new GpuExternalSurface.SharedSurface(frame);
        var empty = GpuRenderResources.EMPTY;
        var resources = new GpuRenderResources(empty.images(), empty.glyphs(), empty.colors(), id -> source);
        var list = DisplayList.record(c -> {
            c.drawExternalSurface(new ExternalSurfaceId(2), 1, new Rect(0, 0, 256, 160));
            c.fillRoundedRect(RoundedRect.of(80,60,48,32,8), Brush.solid(Color.BLACK));
        });
        var scene = Scene.of(1, new Size(256,160), 1, Color.TRANSPARENT, new DisplayListNode(1, Point.ZERO, list));
        var left = MemorySegment.ofArray(new byte[160*1024]);
        var right = MemorySegment.ofArray(new byte[160*1024]);
        try (var output = reader.createTexture(SharedTextureExportCapability.renderDescriptor(256,160,
                GpuTextureFormat.BGRA8_UNORM, "Composite")); var renderer = new GpuRenderer(reader)) {
            renderer.renderToTexture(scene, output, resources, null);
            reader.readback(output, right, 1024);
            var reference = DisplayList.record(c -> {
                c.fillRoundedRect(RoundedRect.of(8, 8, 240, 144, 12), Brush.solid(Color.WHITE));
                c.fillCircle(40, 40, 28, Brush.solid(Color.argb8(0x804568ef)));
                c.fillRoundedRect(RoundedRect.of(80,60,48,32,8), Brush.solid(Color.BLACK));
            });
            try (var expected = new GpuRenderer(writer)) {
                expected.renderToTexture(Scene.of(2, new Size(256,160), 1, Color.TRANSPARENT,
                        new DisplayListNode(2, Point.ZERO, reference)), target.texture(), empty, null);
                writer.readback(target.texture(), left, 1024);
            }
            assertEquals(0, right.get(ValueLayout.JAVA_INT_UNALIGNED, 0));
            assertEquals(0xff000000, right.get(ValueLayout.JAVA_INT_UNALIGNED, 75*1024+100*4));
            assertEquals(-1, left.mismatch(right));
            assertEquals(0, release.get());
        }
        assertEquals(1, release.get());
    }
}
