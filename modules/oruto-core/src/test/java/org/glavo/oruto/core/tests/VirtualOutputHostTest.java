package org.glavo.oruto.core.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Windowless presentation and deterministic scheduling.
@NotNullByDefault
class VirtualOutputHostTest {
    /// Draining is bounded even when a task posts another frame.
    @Test void scheduling() throws InterruptedException {
        try (var host = new VirtualOutputHost(() -> 123L, 2)) {
            assertEquals(123L, host.nanoTime());
            var calls = new ArrayList<Integer>();
            var producer = Thread.ofPlatform().start(() -> {
                host.post(() -> {
                    assertTrue(host.isPlatformThread());
                    calls.add(1);
                    host.post(() -> { calls.add(3); host.requestExit(); });
                });
                host.post(() -> calls.add(2));
            });
            producer.join();
            assertEquals(2, host.drainPending());
            assertEquals(List.of(1, 2), calls);
            host.runLoop();
            assertEquals(List.of(1, 2, 3), calls);
        }
    }

    /// Transparent rendering survives signal updates and physical reallocation.
    @Test void frames() {
        var clock = new long[]{10};
        var cpu = new CPUSurfacePresenter(new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES));
        var host = new VirtualOutputHost(() -> clock[0], 1);
        var surface = host.createWindow(new WindowDescriptor("Capture", new Size(320, 200), false, false));
        var frames = new ArrayList<Long>();
        var tracker = new ResourceLifecycleTracker();
        for (var font : TestFonts.chain().entries()) tracker.registerBorrowed(ResourceKey.of(font.id()), () -> {});
        try (host; var session = new WindowHostSession(host, surface, new UIRuntime(), cpu::present,
                tracker, RenderThreadingMode.INLINE)) {
            surface.setFrameSink((id, w, h, stride, bgra, data, damage) -> {
                assertFalse(bgra);
                assertEquals(id < 3 ? 320 : 800, w);
                assertEquals(id < 3 ? 200 : 480, h);
                assertEquals(w * 4, stride);
                assertEquals(0, data.get(ValueLayout.JAVA_BYTE, 3));
                assertEquals(-1, data.get(ValueLayout.JAVA_BYTE, (long) stride * (h / 2) + w * 2L + 3));
                frames.add(id);
            });
            var count = Signal.ofInt(1);
            session.setBackgroundColor(Color.TRANSPARENT);
            session.mount(BoxWidget.create().style(s -> s.bg(Color.WHITE).rounded(24).paddingInline(16).paddingBlock(16))
                    .child(TextWidget.bind(() -> "A".repeat(count.get())).fonts(TestFonts.chain())));
            clock[0]++;
            session.runtime().runEventBatch(() -> count.set(2));
            session.commit();
            clock[0]++;
            surface.resize(new Size(400, 240), 2);
            session.commit();
            assertEquals(List.of(1L, 2L, 3L), frames);
        }
        assertEquals(SurfaceLifecycleState.CLOSED, surface.lifecycleState());
        assertNull(surface.acquireFrame(1, 1));
    }

    /// Abandoned writes do not affect committed pixels or subsequent damage.
    @Test void leases() {
        try (var host = new VirtualOutputHost()) {
            var window = host.createWindow(new WindowDescriptor("Test", new Size(2, 2), false, false));
            var popup = window.createPopup(new PopupAnchor(Rect.EMPTY, Point.ZERO, PopupFlipRule.NONE), new Size(1, 1));
            window.setBGRAOrder(true);
            try (var frame = Objects.requireNonNull(window.acquireFrame(2, 2))) {
                assertTrue(frame.bgraOrder());
                assertThrows(IllegalStateException.class, () -> window.acquireFrame(2, 2));
                frame.pixels().fill((byte) 4);
                frame.present();
                assertThrows(IllegalStateException.class, frame::present);
            }
            var snapshot = window.lastPresentedPixels();
            try (var frame = Objects.requireNonNull(window.acquireFrame(2, 2))) {
                frame.pixels().fill((byte) 9);
                assertEquals(4, snapshot.get(ValueLayout.JAVA_BYTE, 0));
            }
            try (var frame = Objects.requireNonNull(window.acquireFrame(2, 2))) {
                assertEquals(4, frame.pixels().get(ValueLayout.JAVA_BYTE, 0));
                frame.pixels().set(ValueLayout.JAVA_BYTE, 0, (byte) 7);
                frame.present(new IntRect(0, 0, 1, 1));
            }
            assertEquals(7, snapshot.get(ValueLayout.JAVA_BYTE, 0));
            assertEquals(4, snapshot.get(ValueLayout.JAVA_BYTE, 4));
            window.close();
            assertFalse(snapshot.scope().isAlive());
            assertEquals(SurfaceLifecycleState.CLOSED, popup.lifecycleState());
        }
    }
}
