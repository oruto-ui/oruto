package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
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

    /// Decodes the next PNG and verifies its declared tile extent.
    private static Tile read(WebProbe tab) {
        var packet = tab.tile();
        var b = ByteBuffer.wrap(packet);
        assertEquals(1, b.get());
        var tile = new Tile(b.getLong(), b.getLong(), b.getInt(), b.getInt(),
                new IntRect(b.getInt(), b.getInt(), b.getInt(), b.getInt()), b.get() == 1);
        assertEquals(42, b.position());
        try (var pixels = ImageCodecRegistry.withBuiltins().decode(MemorySegment.ofArray(packet).asSlice(b.position()))) {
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
             var session = new WindowHostSession(host, window, new UiRuntime(), new CpuSurfacePresenter()::present,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var clicks = new AtomicInteger();
            var button = ActionButton.of("Run", clicks::incrementAndGet);
            session.mount(Column.create().children(button, Checkbox.of("Enabled"),
                    ComboBox.of(List.of("One", "Two"), "One"), TextInput.of("")));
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
                            new Size(120, 80), ActionButton.of("Child")));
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

    /// Sparse packets drain on ACK while dense bands share one PNG.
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
                    var first = read(tab);
                    assertEquals(a, first.rect);
                    first.ack(tab);
                    var second = read(tab);
                    assertEquals(b, second.rect);
                    assertTrue(second.frame > first.frame);
                    second.ack(tab);
                    try (var frame = Objects.requireNonNull(frames.acquireFrame(100, 100))) {
                        frame.present(IntDamageRegion.of(a).union(new IntRect(5, 0, 4, 4)));
                    }
                    var dense = read(tab);
                    assertEquals(new IntRect(0, 0, 9, 4), dense.rect);
                    assertTrue(dense.frame > second.frame);
                }
            });
        }
    }

    /// Checks dirty rectangle union and independent catch-up for a late viewer.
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
                    assertEquals(new IntRect(10, 10, 5, 10), update.rect);
                    assertEquals(4, update.frame);
                    update.ack(tab);
                    Tile next = read(tab);
                    assertEquals(new IntRect(50, 40, 4, 3), next.rect);
                    assertTrue(next.frame > update.frame);
                    next.ack(tab);
                }
            });
        }
    }
}
