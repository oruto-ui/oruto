package org.glavo.oruto.platform.wasm.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.wasm.WasmPlatformHost;
import org.glavo.oruto.platform.wasm.WasmWindowSurface;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.output.RawFrameSink;
import org.glavo.oruto.spi.surface.SoftwareFrame;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/// Retained frame semantics independent of the browser's graphics stack.
@NotNullByDefault
class CanvasFramesTest implements RawFrameSink {
    /// Four pixels in a single row.
    private final WasmWindowSurface window = new WasmPlatformHost(System::nanoTime, _ -> {}, this)
            .createWindow(new WindowDescriptor("Test", new Size(4, 1), true, false));
    /// Captured bytes from the last presentation.
    private byte[] bytes = new byte[0];
    /// Last submitted damage bounds.
    private @Nullable IntRect damage;
    /// Number of deliveries to the sink.
    private int calls;
    /// Simulates a browser presentation failure.
    private boolean fail;

    /// Validates the borrowed buffer and copies its bytes before returning.
    @Override public void onFrame(long id, int width, int height, int stride, boolean bgra,
                                  MemorySegment pixels, @Nullable IntRect damage) {
        if (fail) throw new IllegalStateException("Test failure");
        assertEquals(4, width);
        assertEquals(1, height);
        assertEquals(16, stride);
        assertFalse(bgra);
        assertTrue(pixels.isReadOnly());
        bytes = pixels.toArray(ValueLayout.JAVA_BYTE);
        this.damage = damage;
        calls++;
    }

    /// Acquires an active frame through the public SPI.
    private SoftwareFrame acquire() {
        var presentation = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
        return Objects.requireNonNull(presentation.acquireFrame(4, 1));
    }

    /// A renderer can write and submit only once, without racing a second lease.
    @Test void exclusiveLease() {
        try (var frame = acquire()) {
            assertEquals(1, frame.frameId());
            assertThrows(IllegalStateException.class, this::acquire);
            frame.pixels().fill((byte) 1);
            frame.present();
            assertNull(damage);
            assertEquals(16, frame.lastSyncedBytes());
            assertThrows(IllegalStateException.class, frame::pixels);
            assertThrows(IllegalStateException.class, frame::present);
        }
        assertEquals(1, calls);
        assertEquals(1, bytes[15]);
    }

    /// Only clipped, declared pixels are changed, including when the sink sees a bounding box.
    @Test void sparseDamage() {
        try (var frame = acquire()) {
            frame.pixels().fill((byte) 1);
            frame.present();
        }
        try (var frame = acquire()) {
            frame.pixels().fill((byte) 2);
            frame.present(IntDamageRegion.of(List.of(new IntRect(-1, 0, 2, 1), new IntRect(3, 0, 2, 1))));
            assertEquals(new IntRect(0, 0, 4, 1), damage);
            assertArrayEquals(new byte[]{2,2,2,2, 1,1,1,1, 1,1,1,1, 2,2,2,2}, bytes);
        }
        try (var frame = acquire()) {
            frame.pixels().fill((byte) 3);
            frame.present(IntRect.EMPTY);
        }
        assertEquals(2, calls);
        try (var frame = acquire()) {
            assertArrayEquals(bytes, frame.pixels().toArray(ValueLayout.JAVA_BYTE));
        }
    }

    /// The CPU presenter synchronizes only edited tiles, including a partial tile at the edge.
    @Test void exactCpuDamage() {
        var size = new Size(100, 90);
        RawFrameSink sink = (id, width, height, stride, bgra, pixels, bounds) -> {
            calls++;
            if (id == 1) {
                assertNull(bounds);
            } else {
                assertEquals(new IntRect(0, 0, 100, 32), bounds);
                assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 0));
                assertEquals(-1, pixels.get(ValueLayout.JAVA_BYTE, 64 * 4));
                assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 99 * 4));
                assertEquals(-1, pixels.get(ValueLayout.JAVA_BYTE, 32 * stride));
            }
        };
        try (var host = new WasmPlatformHost(System::nanoTime, _ -> {}, sink)) {
            var surface = host.createWindow(new WindowDescriptor("Test", size, true, false));
            var presenter = new CpuSurfacePresenter(SceneRenderResources.EMPTY, 1);
            var group = new GroupNode(1, List.of());
            assertTrue(presenter.present(surface, Scene.of(1, size, 1, Color.WHITE, group), (Rect) null));
            assertEquals(100 * 90 * 4, presenter.lastRenderStats().syncedBytes());

            var dirty = DamageRegion.of(List.of(new Rect(1, 1, 1, 1), new Rect(98, 1, 1, 1)));
            var scene = Scene.of(2, size, 1, Color.BLACK, group);
            assertTrue(presenter.present(surface, scene, dirty));
            assertEquals((32 + 4) * 32 * 4, presenter.lastRenderStats().syncedBytes());
            assertTrue(presenter.present(surface, scene, Rect.EMPTY));
            assertEquals(0, presenter.lastRenderStats().syncedBytes());
            assertEquals(2, calls);
        }
    }

    /// A failed exact update preserves the last accepted pixels and frame identity.
    @Test void exactRollback() {
        var first = IntDamageRegion.of(new IntRect(0, 0, 1, 1));
        try (var frame = acquire()) {
            frame.pixels().asSlice(0, 4).fill((byte) 7);
            frame.presentExact(first);
            assertEquals(4, frame.lastSyncedBytes());
        }
        fail = true;
        try (var frame = acquire()) {
            frame.pixels().asSlice(0, 4).fill((byte) 9);
            assertThrows(IllegalStateException.class, () -> frame.presentExact(first));
            assertEquals(0, frame.lastSyncedBytes());
        }
        try (var frame = acquire()) {
            assertEquals(2, frame.frameId());
            assertArrayEquals(bytes, frame.pixels().toArray(ValueLayout.JAVA_BYTE));
        }
    }

    /// Neither a discarded write nor a failing sink publishes dirty bytes.
    @Test void rollback() {
        try (var frame = acquire()) {
            frame.pixels().fill((byte) 9);
        }
        fail = true;
        try (var frame = acquire()) {
            assertEquals(0, frame.pixels().get(ValueLayout.JAVA_BYTE, 0));
            frame.pixels().fill((byte) 5);
            assertThrows(IllegalStateException.class, frame::present);
        }
        fail = false;
        try (var frame = acquire()) {
            assertEquals(1, frame.frameId());
            assertEquals(0, frame.pixels().get(ValueLayout.JAVA_BYTE, 0));
        }
    }

    /// Stale writes cannot reach a replacement buffer or invalidate a newer lease.
    @Test void retiredFrame() {
        assertNull(window.acquireFrame(2, 1));
        var first = acquire();
        window.resize(new Size(2, 0.5f), 2);
        assertThrows(IllegalStateException.class, first::present);
        try (var second = acquire()) {
            first.close();
            assertNotNull(second.pixels());
            window.setVisible(false);
            assertThrows(IllegalStateException.class, second::present);
            assertNull(window.acquireFrame(4, 1));
        }
        window.setVisible(true);
        try (var frame = acquire()) {
            window.close();
            assertThrows(IllegalStateException.class, frame::pixels);
        }
        assertNull(window.acquireFrame(4, 1));
        assertEquals(0, calls);
    }
}
