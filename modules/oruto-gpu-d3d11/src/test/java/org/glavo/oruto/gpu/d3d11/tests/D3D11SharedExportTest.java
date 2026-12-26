package org.glavo.oruto.gpu.d3d11.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;
import java.lang.foreign.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.gpu.d3d11.internal.D3D11Device;

/// Cross-device DXGI interoperation.
@NotNullByDefault
class D3D11SharedExportTest {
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

    /// Read through an independently opened device before accessing the producer.
    private static void compare(D3D11Device writer, D3D11Device reader, SharedRenderTarget target, long handle) {
        var desc = target.descriptor();
        int row = desc.width() * 4;
        var left = MemorySegment.ofArray(new byte[row * desc.height()]);
        var right = MemorySegment.ofArray(new byte[row * desc.height()]);
        try (var imported = reader.openSharedTextureForTest(handle, desc.width(), desc.height(), desc.format())) {
            reader.readback(imported, right, row);
            writer.readback(target.texture(), left, row);
            assertEquals(-1L, left.mismatch(right));
            assertEquals(0, right.get(ValueLayout.JAVA_INT_UNALIGNED, 0));
            assertEquals(255, Byte.toUnsignedInt(right.get(ValueLayout.JAVA_BYTE, row * 40L + 40 * 4 + 3)));
        }
    }
}
