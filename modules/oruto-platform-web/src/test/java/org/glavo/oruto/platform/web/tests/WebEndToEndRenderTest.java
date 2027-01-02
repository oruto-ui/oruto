package org.glavo.oruto.platform.web.tests;

import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.widgets.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises the complete logical commit to unified Opcode 1 raster path over a real socket.
@NotNullByDefault
final class WebEndToEndRenderTest {
    /// Decodes the next unified Opcode 1 packet and verifies single-rect baseline content.
    private static RasterTestDecoder.DecodedPacket readSingle(WebProbe tab) {
        var packet = RasterTestDecoder.decode(tab.tile());
        assertEquals(1, packet.rects().size());
        var first = packet.rects().getFirst();
        if (packet.reset()) {
            assertEquals(new IntRect(0, 0, packet.width(), packet.height()), first.rect());
        }
        if (packet.reset() && packet.width() == 640) {
            byte[] rgba = first.rgba();
            int base = first.pixel(0, 0);
            boolean varied = false;
            for (int y = 0; y < first.rect().height() && !varied; y++) {
                for (int x = 0; x < first.rect().width(); x++) {
                    if (first.pixel(x, y) != base) {
                        varied = true;
                        break;
                    }
                }
            }
            assertTrue(varied && rgba.length == 640 * 360 * 4, "The controls must paint over the background");
        }
        return packet;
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
                    var first = readSingle(tab);
                    assertTrue(first.reset());
                    assertEquals(640, first.width());
                    assertEquals(360, first.height());
                    first.ack(tab);
                    for (String action : List.of("DOWN", "UP")) {
                        tab.send("""
                                {"type":"pointer","action":"%s","pointerId":1,"button":1,"x":%s,"y":%s}
                                """.formatted(action, bounds.x() + 8, bounds.y() + 8));
                    }
                    until(host, () -> clicks.get() == 1 && session.runtime().commitVersion() > version);
                    var update = readSingle(tab);
                    assertFalse(update.reset());
                    var rect = update.rects().getFirst().rect();
                    assertTrue(rect.width() * rect.height() < 640 * 360);
                    update.ack(tab);
                    var popup = call(host, () -> session.openPopup(
                            new PopupAnchor(bounds, new Point(0, 0), PopupFlipRule.NONE),
                            new Size(120, 80), ActionButtonWidget.of("Child")));
                    tab.await("popup_open");
                    var child = readSingle(tab);
                    if (child.surfaceId() == first.surfaceId()) {
                        child.ack(tab);
                        child = readSingle(tab);
                    }
                    assertNotEquals(first.surfaceId(), child.surfaceId());
                    assertEquals(120, child.width());
                    assertTrue(child.reset());
                    call(host, () -> { popup.close(); return true; });
                    tab.await("popup_close");
                    tab.send("""
                            {"type":"metrics","width":420,"height":240,"scaleFactor":2}
                            """);
                    var resized = readSingle(tab);
                    assertTrue(resized.reset());
                    assertEquals(840, resized.width());
                    assertEquals(480, resized.height());
                }
            });
        }
    }

    /// Sparse updates travel atomically in one multi-rect Opcode 1 packet while nearby updates coalesce.
    @Test void sparseAndDenseDamage() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(100, 100), true, true))) {
            var frames = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            try (var frame = Objects.requireNonNull(frames.acquireFrame(100, 100))) {
                frame.present();
            }
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    readSingle(tab).ack(tab);
                    var a = new IntRect(0, 0, 4, 4);
                    var b = new IntRect(96, 96, 4, 4);
                    try (var frame = Objects.requireNonNull(frames.acquireFrame(100, 100))) {
                        frame.present(IntDamageRegion.of(a).union(b));
                        assertEquals(128, frame.lastSyncedBytes());
                    }
                    var batch = RasterTestDecoder.decode(tab.tile());
                    assertFalse(batch.reset());
                    assertEquals(List.of(a, b), batch.rects().stream().map(RasterTestDecoder.DecodedRect::rect).toList());
                    batch.ack(tab);
                    try (var frame = Objects.requireNonNull(frames.acquireFrame(100, 100))) {
                        frame.present(IntDamageRegion.of(a).union(new IntRect(5, 0, 4, 4)));
                    }
                    var dense = readSingle(tab);
                    assertEquals(new IntRect(0, 0, 9, 4), dense.rects().getFirst().rect());
                    assertTrue(dense.frameId() > batch.frameId());
                }
            });
        }
    }

    /// Far-apart rects use one multi-rect Opcode 1 packet; nearby rects coalesce into one rect entry.
    @Test void atomicMultiRectBatchAndCoalescing() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Batch", new Size(640, 360), true, true))) {
            var frames = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            try (var frame = Objects.requireNonNull(frames.acquireFrame(640, 360))) {
                frame.pixels().fill((byte) 0x20);
                frame.pixels().set(ValueLayout.JAVA_INT_UNALIGNED, 0, 0xff000000);
                frame.present();
            }
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    readSingle(tab).ack(tab);
                    var topLeft = new IntRect(0, 0, 32, 32);
                    var bottomRight = new IntRect(608, 328, 32, 32);
                    try (var frame = Objects.requireNonNull(frames.acquireFrame(640, 360))) {
                        var mem = frame.pixels();
                        for (int y = topLeft.y(); y < topLeft.bottom(); y++) {
                            for (int x = topLeft.x(); x < topLeft.right(); x++) {
                                mem.set(ValueLayout.JAVA_INT_UNALIGNED, ((long) y * 640 + x) * 4, 0xff112233);
                            }
                        }
                        for (int y = bottomRight.y(); y < bottomRight.bottom(); y++) {
                            for (int x = bottomRight.x(); x < bottomRight.right(); x++) {
                                mem.set(ValueLayout.JAVA_INT_UNALIGNED, ((long) y * 640 + x) * 4, 0xff445566);
                            }
                        }
                        frame.present(IntDamageRegion.of(topLeft).union(bottomRight));
                    }
                    var batch = RasterTestDecoder.decode(tab.tile());
                    assertEquals(640, batch.width());
                    assertEquals(360, batch.height());
                    assertFalse(batch.reset());
                    assertTrue(batch.copyRects().isEmpty());
                    assertEquals(2, batch.rects().size());
                    assertEquals(topLeft, batch.rects().get(0).rect());
                    assertEquals(bottomRight, batch.rects().get(1).rect());
                    assertEquals(0xff112233, batch.rects().get(0).pixel(0, 0));
                    assertEquals(0xff445566, batch.rects().get(1).pixel(0, 0));
                    batch.ack(tab);

                    // Present a nearby pair (1024-px gap <= 4096) and verify a single merged rect arrives.
                    try (var frame = Objects.requireNonNull(frames.acquireFrame(640, 360))) {
                        frame.present(IntDamageRegion.of(new IntRect(0, 0, 32, 32)).union(new IntRect(64, 0, 32, 32)));
                    }
                    var merged = readSingle(tab);
                    assertEquals(new IntRect(0, 0, 96, 32), merged.rects().getFirst().rect());
                    assertTrue(merged.frameId() > batch.frameId());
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
                    var first = readSingle(tab);
                    for (var rect : List.of(new IntRect(10, 10, 5, 10), IntRect.EMPTY, new IntRect(50, 40, 4, 3))) {
                        try (var frame = Objects.requireNonNull(frames.acquireFrame(100, 100))) {
                            frame.pixels().fill((byte) 127);
                            frame.present(rect);
                        }
                    }
                    try (var other = new WebProbe(host)) {
                        assertTrue(readSingle(other).reset());
                    }
                    first.ack(tab);
                    var update = readSingle(tab);
                    assertEquals(new IntRect(10, 10, 44, 33), update.rects().getFirst().rect());
                    assertEquals(4, update.frameId());
                    update.ack(tab);
                }
            });
        }
    }
}
