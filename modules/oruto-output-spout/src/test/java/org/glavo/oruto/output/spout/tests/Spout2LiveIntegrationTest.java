package org.glavo.oruto.output.spout.tests;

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

import org.glavo.oruto.output.spout.*;
import java.nio.charset.StandardCharsets;
import static org.glavo.oruto.output.spout.internal.Kernel32Call.*;
import static org.glavo.oruto.output.spout.internal.Spout2Protocol.*;

/// Independent receiver for discovery, resize and pixel verification.
@NotNullByDefault
class Spout2LiveIntegrationTest {
    /// Opens existing records with read-only rights.
    @SuppressWarnings("restricted")
    private static MemorySegment read(Arena arena, String name, int bytes) {
        var mapping = OpenFileMappingW.pointer(4, 0, arena.allocateFrom(name, StandardCharsets.UTF_16LE));
        try {
            var view = MapViewOfFile.pointer(mapping, 4, 0, 0, 0L);
            return view.reinterpret(bytes, arena, ignored -> UnmapViewOfFile.invoke(view)).asReadOnly();
        } finally {
            CloseHandle.invoke(mapping);
        }
    }

    /// Receives two frames while both shared textures are alive.
    @Test void receive() {
        Assumptions.assumeTrue(new Spout2OutputProvider().isAvailable());
        String name = "OrutoTest-" + ProcessHandle.current().pid() + "-" + System.nanoTime();
        try (var a = new D3D11Device(true); var b = new D3D11Device(true);
             var renderer = new GpuRenderer(a); var arena = Arena.ofConfined();
             var first = a.createSharedRenderTarget(256, 160, GpuTextureFormat.BGRA8_UNORM, "First");
             var next = a.createSharedRenderTarget(320, 180, GpuTextureFormat.BGRA8_UNORM, "Second")) {
            MemorySegment names, metadata;
            try (var sender = new Spout2Sender(name)) {
                names = read(arena, SENDER_NAMES_MAP, DEFAULT_MAX_SENDERS * MAX_NAME_LENGTH);
                metadata = read(arena, name, SHARED_TEXTURE_INFO_BYTES);
                assertTrue(listSenders(names).contains(name));
                assertThrows(IllegalStateException.class, () -> new Spout2Sender(name));
                long last = 0;
                for (var target : new SharedRenderTarget[]{first, next}) {
                    var desc = target.descriptor();
                    renderer.renderToTexture(scene(desc.width(), desc.height(), target == first ? Color.WHITE : Color.BLACK),
                            target.texture(), GpuRenderResources.EMPTY, null);
                    sender.publish(target);
                    var info = readSharedTextureInfo(metadata);
                    assertEquals(desc.width(), info.width());
                    assertEquals(desc.height(), info.height());
                    assertEquals(87, info.dxgiFormat());
                    long handle = Integer.toUnsignedLong(info.shareHandle());
                    assertNotEquals(last, handle);
                    compare(a, b, target, handle);
                    last = handle;
                }
                assertEquals(2, sender.publishedFrameCount());
            }
            assertFalse(listSenders(names).contains(name));
            assertEquals(0, readSharedTextureInfo(metadata).shareHandle());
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
