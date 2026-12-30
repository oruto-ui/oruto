package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.widgets.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises the complete logical commit to physical PNG path over a real socket.
@NotNullByDefault
final class WebEndToEndRenderTest {
    /// Header values are checked against the encoded PNG, independently of the browser.
    @NotNullByDefault
    private record Tile(long surface, long frame, int width, int height, IntRect rect, boolean full) {
        /// Releases the next pending region for this surface.
        void ack(WebProbe tab) {
            tab.send("""
                    {"type":"frame_ack","surfaceId":%d,"frameId":%d}
                    """.formatted(surface, frame));
        }
    }

    /// Decoded multi-rectangle Opcode 3 batch.
    @NotNullByDefault
    private record Batch(long surface, long frame, int width, int height, boolean reset, List<IntRect> rects) {
        /// Releases the next pending update for this surface.
        void ack(WebProbe tab) {
            tab.send("""
                    {"type":"frame_ack","surfaceId":%d,"frameId":%d}
                    """.formatted(surface, frame));
        }
    }

    /// Decodes an Opcode 3 batch and validates every embedded PNG against its rectangle and pixel value.
    private static Batch readBatch(WebProbe tab) {
        var packet = tab.tile();
        var b = ByteBuffer.wrap(packet);
        assertEquals(3, b.get());
        long surface = b.getLong();
        long frame = b.getLong();
        int width = b.getInt();
        int height = b.getInt();
        boolean reset = (b.get() & 1) != 0;
        int count = Short.toUnsignedInt(b.getShort());
        assertEquals(28, b.position());
        assertTrue(count >= 2);
        var rects = new java.util.ArrayList<IntRect>(count);
        var seg = MemorySegment.ofArray(packet);
        for (int i = 0; i < count; i++) {
            var rect = new IntRect(b.getInt(), b.getInt(), b.getInt(), b.getInt());
            int len = b.getInt();
            assertTrue(len > 0);
            try (var pixels = ImageCodecRegistry.createDefault().decode(seg.asSlice(b.position(), len))) {
                assertEquals(rect.width(), pixels.width());
                assertEquals(rect.height(), pixels.height());
            }
            b.position(b.position() + len);
            rects.add(rect);
        }
        assertEquals(packet.length, b.position());
        return new Batch(surface, frame, width, height, reset, List.copyOf(rects));
    }

    /// Decodes the next PNG and verifies its declared tile extent.
    private static Tile read(WebProbe tab) {
        var packet = tab.tile();
        var b = ByteBuffer.wrap(packet);
        assertEquals(1, b.get());
        var tile = new Tile(b.getLong(), b.getLong(), b.getInt(), b.getInt(),
                new IntRect(b.getInt(), b.getInt(), b.getInt(), b.getInt()), b.get() == 1);
        assertEquals(42, b.position());
        try (var pixels = ImageCodecRegistry.createDefault().decode(MemorySegment.ofArray(packet).asSlice(b.position()))) {
            assertEquals(tile.rect.width(), pixels.width());
            assertEquals(tile.rect.height(), pixels.height());
            if (tile.full) assertEquals(new IntRect(0, 0, tile.width, tile.height), tile.rect);
            if (tile.full && tile.width == 640) {
                var data = pixels.segment();
                int first = data.get(java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED, 0);
                boolean varied = false;
                for (long i = 4; i < data.byteSize(); i += 4) {
                    if (data.get(java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED, i) != first) {
                        varied = true;
                        break;
                    }
                }
                assertTrue(varied, "The controls must paint over the background");
            }
        }
        return tile;
    }

    /// Checks partial repaints, isolated popup delivery and a full high-density resize.
    @Test void controlsPopupAndDpr() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(640, 360), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), new CPUSurfacePresenter()::present,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var clicks = new AtomicInteger();
            var button = ActionButtonWidget.of("Run", clicks::incrementAndGet);
            session.mount(ColumnWidget.create().children(button, CheckboxWidget.of("Enabled"),
                    ComboBoxWidget.of(List.of("One", "Two"), "One"), TextInput.of("")));
            Rect bounds = Objects.requireNonNull(button.layoutGeometry()).logicalBounds();
            long version = session.runtime().commitVersion();
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    Tile first = read(tab);
                    assertTrue(first.full);
                    assertEquals(640, first.width);
                    assertEquals(360, first.height);
                    first.ack(tab);
                    for (String action : List.of("DOWN", "UP")) {
                        tab.send("""
                                {"type":"pointer","action":"%s","pointerId":1,"button":1,"x":%s,"y":%s}
                                """.formatted(action, bounds.x() + 8, bounds.y() + 8));
                    }
                    until(host, () -> clicks.get() == 1 && session.runtime().commitVersion() > version);
                    Tile update = read(tab);
                    assertFalse(update.full);
                    assertTrue(update.rect.width() * update.rect.height() < 640 * 360);
                    update.ack(tab);
                    var popup = call(host, () -> session.openPopup(
                            new PopupAnchor(bounds, new Point(0, 0), PopupFlipRule.NONE),
                            new Size(120, 80), ActionButtonWidget.of("Child")));
                    tab.await("popup_open");
                    Tile child = read(tab);
                    if (child.surface == first.surface) {
                        child.ack(tab);
                        child = read(tab);
                    }
                    assertNotEquals(first.surface, child.surface);
                    assertEquals(120, child.width);
                    assertTrue(child.full);
                    call(host, () -> { popup.close(); return true; });
                    tab.await("popup_close");
                    tab.send("""
                            {"type":"metrics","width":420,"height":240,"scaleFactor":2}
                            """);
                    Tile resized = read(tab);
                    assertTrue(resized.full);
                    assertEquals(840, resized.width);
                    assertEquals(480, resized.height);
                }
            });
        }
    }

    /// Sparse updates travel atomically in Opcode 3 while nearby updates coalesce into Opcode 1.
    @Test void sparseAndDenseDamage() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(100, 100), true, true))) {
            var frames = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            try (var frame = Objects.requireNonNull(frames.acquireFrame(100, 100))) {
                frame.present();
            }
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    read(tab).ack(tab);
                    var a = new IntRect(0, 0, 4, 4);
                    var b = new IntRect(96, 96, 4, 4);
                    try (var frame = Objects.requireNonNull(frames.acquireFrame(100, 100))) {
                        frame.present(IntDamageRegion.of(a).union(b));
                        assertEquals(128, frame.lastSyncedBytes());
                    }
                    var batch = readBatch(tab);
                    assertFalse(batch.reset);
                    assertEquals(List.of(a, b), batch.rects);
                    batch.ack(tab);
                    try (var frame = Objects.requireNonNull(frames.acquireFrame(100, 100))) {
                        frame.present(IntDamageRegion.of(a).union(new IntRect(5, 0, 4, 4)));
                    }
                    var dense = read(tab);
                    assertEquals(new IntRect(0, 0, 9, 4), dense.rect);
                    assertTrue(dense.frame > batch.frame);
                }
            });
        }
    }

    /// Far-apart rects use one Opcode 3 packet; nearby rects coalesce into one Opcode 1 packet.
    @Test void atomicMultiRectBatchAndCoalescing() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Batch", new Size(640, 360), true, true))) {
            var frames = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            try (var frame = Objects.requireNonNull(frames.acquireFrame(640, 360))) {
                frame.pixels().fill((byte) 0x20);
                frame.pixels().set(java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED, 0, 0xff000000);
                frame.present();
            }
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    read(tab).ack(tab);
                    var topLeft = new IntRect(0, 0, 32, 32);
                    var bottomRight = new IntRect(608, 328, 32, 32);
                    try (var frame = Objects.requireNonNull(frames.acquireFrame(640, 360))) {
                        var mem = frame.pixels();
                        for (int y = topLeft.y(); y < topLeft.bottom(); y++) {
                            for (int x = topLeft.x(); x < topLeft.right(); x++) {
                                mem.set(java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED, ((long) y * 640 + x) * 4, 0xff112233);
                            }
                        }
                        for (int y = bottomRight.y(); y < bottomRight.bottom(); y++) {
                            for (int x = bottomRight.x(); x < bottomRight.right(); x++) {
                                mem.set(java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED, ((long) y * 640 + x) * 4, 0xff445566);
                            }
                        }
                        frame.present(IntDamageRegion.of(topLeft).union(bottomRight));
                    }
                    var raw = tab.tile();
                    var buf = ByteBuffer.wrap(raw);
                    assertEquals(3, buf.get());
                    long surfaceId = buf.getLong();
                    long frameId = buf.getLong();
                    assertEquals(640, buf.getInt());
                    assertEquals(360, buf.getInt());
                    assertEquals(0, buf.get());
                    assertEquals(2, Short.toUnsignedInt(buf.getShort()));
                    int[] expectedPixels = {0xff112233, 0xff445566};
                    IntRect[] expectedRects = {topLeft, bottomRight};
                    var seg = MemorySegment.ofArray(raw);
                    for (int i = 0; i < 2; i++) {
                        var r = new IntRect(buf.getInt(), buf.getInt(), buf.getInt(), buf.getInt());
                        assertEquals(expectedRects[i], r);
                        int len = buf.getInt();
                        try (var decoded = ImageCodecRegistry.createDefault().decode(seg.asSlice(buf.position(), len))) {
                            assertEquals(32, decoded.width());
                            assertEquals(32, decoded.height());
                            assertEquals(expectedPixels[i],
                                    decoded.segment().get(java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED, 0));
                        }
                        buf.position(buf.position() + len);
                    }
                    assertEquals(raw.length, buf.position());
                    tab.send("""
                            {"type":"frame_ack","surfaceId":%d,"frameId":%d}
                            """.formatted(surfaceId, frameId));

                    // Present a nearby pair (1024-px gap <= 4096) and verify a single Opcode 1 arrives (no lingering packet).
                    try (var frame = Objects.requireNonNull(frames.acquireFrame(640, 360))) {
                        frame.present(IntDamageRegion.of(new IntRect(0, 0, 32, 32)).union(new IntRect(64, 0, 32, 32)));
                    }
                    var merged = read(tab);
                    assertEquals(new IntRect(0, 0, 96, 32), merged.rect);
                    assertTrue(merged.frame > frameId);
                    merged.ack(tab);
                }
            });
        }
    }

    /// Checks dirty rectangle coalescing and independent catch-up for a late viewer.
    @Test void slowReaderAndLateJoin() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(100, 100), true, true))) {
            var frames = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            try (var frame = Objects.requireNonNull(frames.acquireFrame(100, 100))) {
                frame.present();
            }
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    Tile first = read(tab);
                    for (var rect : List.of(new IntRect(10, 10, 5, 10), IntRect.EMPTY, new IntRect(50, 40, 4, 3))) {
                        try (var frame = Objects.requireNonNull(frames.acquireFrame(100, 100))) {
                            frame.pixels().fill((byte) 127);
                            frame.present(rect);
                        }
                    }
                    try (var other = new WebProbe(host)) {
                        assertTrue(read(other).full);
                    }
                    first.ack(tab);
                    Tile update = read(tab);
                    assertEquals(new IntRect(10, 10, 44, 33), update.rect);
                    assertEquals(4, update.frame);
                    update.ack(tab);
                }
            });
        }
    }
}
