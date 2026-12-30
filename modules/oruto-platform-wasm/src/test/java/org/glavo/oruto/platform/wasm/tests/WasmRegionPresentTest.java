package org.glavo.oruto.platform.wasm.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.wasm.WasmPlatformHost;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/// Simulates retaining Canvas 2D uploads without loading browser interop on the JVM.
@NotNullByDefault
final class WasmRegionPresentTest implements WasmPlatformHost.RegionSink {
    /// Display storage owned by the test canvas, independent of Java transfer storage.
    private final byte[] canvas = new byte[1920 * 1080 * 4];
    /// Uploaded rectangles for the last frame.
    private final List<IntRect> transfers = new ArrayList<>();
    /// Most recent frame identifier.
    private long lastId;

    /// Copies each local rectangle into its physical position on the simulated canvas.
    @Override public void onRegion(long id, int width, int height, IntRect rect, int stride, MemorySegment pixels) {
        if (lastId != id) {
            assertTrue(id > lastId);
            transfers.clear();
            lastId = id;
        }
        transfers.add(rect);
        assertTrue(pixels.isReadOnly());
        assertEquals(rect.width() * 4, stride);
        assertEquals((long) stride * rect.height(), pixels.byteSize());
        assertTrue(pixels.byteSize() <= 256 * 1024);
        var target = MemorySegment.ofArray(canvas);
        for (int y = 0; y < rect.height(); y++) {
            MemorySegment.copy(pixels, (long) y * stride, target,
                    ((long) (rect.y() + y) * width + rect.x()) * 4, stride);
        }
    }

    /// An explicit region receiver makes any accidental legacy upload a failure.
    private WasmPlatformHost host() {
        return new WasmPlatformHost(System::nanoTime, _ -> {},
                (id, w, h, stride, bgra, data, damage) -> fail("Unexpected full-frame upload"), this);
    }

    /// Corner changes leave the center of the canvas untouched.
    private static Scene scene(int width, int height, Color color) {
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(1, 1, 5, 5), Brush.solid(color));
            c.fillRect(new Rect(width - 6, height - 6, 5, 5), Brush.solid(color));
            c.fillCircle(width / 2f, height / 2f, 48, Brush.solid(Color.srgb(.1f, .7f, .5f)));
        });
        return Scene.of(1, new Size(width, height), 1, Color.WHITE, new DisplayListNode(1, Point.ZERO, list));
    }

    /// Compares the retaining display to an independent contiguous render.
    private void verify(Scene scene) {
        int w = (int) scene.viewportSize().width(), h = (int) scene.viewportSize().height();
        var expected = new byte[w * h * 4];
        new CPURenderer(1).render(scene, CPURenderTarget.of(MemorySegment.ofArray(expected), w, h, w * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB));
        assertEquals(-1L, MemorySegment.ofArray(expected).mismatch(MemorySegment.ofArray(canvas).asSlice(0, expected.length)));
    }

    /// Full initialization, exact sparse damage, resize and resume use the right retention policy.
    @Test void canvasUploads() {
        try (var host = host()) {
            var window = host.createWindow(new WindowDescriptor("", new Size(1920, 1080), true, false));
            var cap = Objects.requireNonNull(window.queryCapability(SoftwareRegionPresentCapability.class));
            assertTrue(cap.prefersRegionPresentation());
            assertNotNull(window.queryCapability(SoftwarePresentCapability.class));
            var presenter = new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1);
            var first = scene(1920, 1080, Color.BLACK);
            var damage = DamageRegion.of(new Rect(0, 0, 8, 8)).union(new Rect(1912, 1072, 8, 8));
            assertTrue(presenter.present(window, first, damage));
            assertEquals(34, transfers.size());
            assertEquals(1920 * 1080 * 4, presenter.lastRenderStats().syncedBytes());
            verify(first);
            var next = scene(1920, 1080, Color.srgb(1, 0, 0));
            assertTrue(presenter.present(window, next, damage));
            assertEquals(List.of(new IntRect(0, 0, 32, 32), new IntRect(1888, 1056, 32, 24)), transfers);
            assertEquals(32 * (32 + 24) * 4, presenter.lastRenderStats().syncedBytes());
            verify(next);
            window.resize(new Size(333, 211), 1);
            assertNull(cap.beginFrame(1920, 1080));
            var small = scene(333, 211, Color.BLACK);
            assertTrue(presenter.present(window, small, damage));
            assertEquals(333 * 211 * 4, presenter.lastRenderStats().syncedBytes());
            verify(small);
            window.setVisible(false);
            assertNull(cap.beginFrame(333, 211));
            window.setVisible(true);
            assertTrue(presenter.present(window, small, damage));
            assertEquals(333 * 211 * 4, presenter.lastRenderStats().syncedBytes());
            verify(small);
        }
    }

    /// Invalidation retires active borrows and abandoned uploads invalidate the baseline.
    @Test void lifetime() {
        try (var host = host()) {
            var window = host.createWindow(new WindowDescriptor("", new Size(320, 240), true, false));
            var tile = new IntRect(0, 0, 32, 32);
            var presenter = new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1);
            assertTrue(presenter.present(window, scene(320, 240, Color.WHITE), (DamageRegion) null));
            try (var frame = Objects.requireNonNull(window.beginFrame(320, 240))) {
                assertTrue(frame.constraints().retainsPixels());
                assertThrows(IllegalArgumentException.class, () -> frame.acquireRegion(new IntRect(0, 0, 320, 240)));
                assertThrows(IllegalArgumentException.class, () -> frame.acquireRegion(new IntRect(1, 0, 32, 32)));
                try (var lease = Objects.requireNonNull(frame.acquireRegion(tile))) {
                    assertThrows(IllegalStateException.class, () -> frame.acquireRegion(tile));
                    assertThrows(IllegalStateException.class, () -> window.acquireFrame(320, 240));
                    lease.present();
                    assertThrows(IllegalStateException.class, lease::present);
                }
            }
            try (var frame = Objects.requireNonNull(window.beginFrame(320, 240))) {
                assertFalse(frame.constraints().retainsPixels());
                try (var lease = Objects.requireNonNull(frame.acquireRegion(tile))) {
                    window.setVisible(false);
                    assertThrows(IllegalStateException.class, lease::pixels);
                    assertNull(frame.acquireRegion(tile));
                }
            }
            window.setVisible(true);
            try (var frame = Objects.requireNonNull(window.beginFrame(320, 240))) {
                assertFalse(frame.constraints().retainsPixels());
                byte[] storage;
                try (var first = Objects.requireNonNull(frame.acquireRegion(tile))) {
                    var bytes = (byte[]) first.pixels().heapBase().orElseThrow();
                    assertEquals(256 * 1024, bytes.length);
                    storage = bytes;
                    first.present();
                }
                try (var second = Objects.requireNonNull(frame.acquireRegion(new IntRect(32, 0, 32, 32)))) {
                    assertSame(storage, second.pixels().heapBase().orElseThrow());
                }
            }
        }
    }

    /// Two nearby 1-tile updates separated by a single clean tile merge into one upload.
    @Test void coalescesNearbyTiles() {
        try (var host = host()) {
            var window = host.createWindow(new WindowDescriptor("", new Size(320, 128), true, false));
            var presenter = new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1);
            var first = nearbyScene(320, 128, Color.BLACK);
            assertTrue(presenter.present(window, first, (DamageRegion) null));
            verify(first);
            var next = nearbyScene(320, 128, Color.srgb(0.2f, 0.4f, 0.9f));
            var nearby = DamageRegion.of(new Rect(1, 1, 5, 5)).union(new Rect(65, 1, 5, 5));
            assertTrue(presenter.present(window, next, nearby));
            assertEquals(List.of(new IntRect(0, 0, 96, 32)), transfers);
            assertEquals(96L * 32 * 4, presenter.lastRenderStats().syncedBytes());
            verify(next);
        }
    }

    /// Scene with two nearby rects separated by a single 32-pixel gap tile.
    private static Scene nearbyScene(int width, int height, Color color) {
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(1, 1, 5, 5), Brush.solid(color));
            c.fillRect(new Rect(65, 1, 5, 5), Brush.solid(color));
        });
        return Scene.of(1, new Size(width, height), 1, Color.WHITE, new DisplayListNode(1, Point.ZERO, list));
    }
}
