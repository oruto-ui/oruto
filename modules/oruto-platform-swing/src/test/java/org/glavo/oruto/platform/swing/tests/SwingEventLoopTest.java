package org.glavo.oruto.platform.swing.tests;

import org.glavo.oruto.platform.swing.SwingPlatformHost;
import org.glavo.oruto.platform.swing.internal.SwingEventLoop;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import java.awt.EventQueue;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Swing drives both UI callbacks and monotonic one-shot deadlines.
@NotNullByDefault
class SwingEventLoopTest {
    /// A burst of platform requests produces one paint and leaves no idle alarm.
    @Test void wakeups() throws Exception {
        var checked = new CompletableFuture<Boolean>();
        SwingUtilities.invokeAndWait(() -> {
            var host = SwingPlatformHost.attach();
            var surface = host.createWindow(new org.glavo.oruto.spi.host.WindowDescriptor("Test", new org.glavo.oruto.base.geometry.Size(320, 240), true, true));
            var paints = new ArrayList<Thread>();
            surface.setEventListener(new SurfaceEventListener() {
                /// Records the dispatch thread of each coalesced request.
                @Override public void onPaintRequested() { paints.add(Thread.currentThread()); }
            });
            for (int i = 0; i < 100; i++) surface.requestWakeup();
            EventQueue.invokeLater(() -> {
                try (host) {
                    assertEquals(List.of(Thread.currentThread()), paints);
                    assertFalse(((SwingEventLoop) host.eventLoop()).timerRunning());
                    checked.complete(true);
                } catch (Throwable failure) {
                    checked.completeExceptionally(failure);
                }
            });
        });
        assertTrue(checked.get(5, TimeUnit.SECONDS));
    }

    /// Cancellation re-arms the earliest remaining deadline and leaves no periodic timer.
    @Test void alarms() throws Exception {
        assertThrows(IllegalStateException.class, SwingPlatformHost::attach);
        var result = new CompletableFuture<SwingEventLoop>();
        var events = new ArrayList<String>();
        var drained = new CountDownLatch(3);
        SwingUtilities.invokeAndWait(() -> {
            var loop = new SwingEventLoop();
            assertTrue(loop.isPlatformThread());
            assertThrows(UnsupportedOperationException.class, loop::runLoop);
            assertFalse(loop.timerRunning());
            var cancel = loop.scheduleAt(System.nanoTime() + TimeUnit.MINUTES.toNanos(1), () -> events.add("late"));
            assertTrue(loop.timerRunning());
            cancel.run();
            assertFalse(loop.timerRunning());
            long now = System.nanoTime();
            loop.scheduleAt(now + 15_000_000, () -> {
                events.add("second");
                drained.countDown();
            });
            loop.scheduleAt(now, () -> events.add("cancelled")).run();
            loop.scheduleAt(now, () -> {
                events.add("first");
                drained.countDown();
            });
            result.complete(loop);
        });
        var loop = result.join();
        assertFalse(loop.isPlatformThread());
        assertThrows(IllegalStateException.class, () -> loop.scheduleAt(0, () -> {}));
        loop.post(() -> {
            if (EventQueue.isDispatchThread()) drained.countDown();
        });
        assertTrue(drained.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of("first", "second"), events);
            assertFalse(loop.timerRunning());
            loop.post(() -> events.add("closed"));
            loop.scheduleAt(System.nanoTime(), () -> events.add("closed"));
            loop.close();
            assertFalse(loop.timerRunning());
        });
        SwingUtilities.invokeAndWait(() -> assertEquals(List.of("first", "second"), events));
    }
}
