package org.glavo.oruto.spi.tests;

import java.util.List;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.FramePacingMode;
import org.glavo.oruto.spi.surface.PacedWakeupController;
import org.glavo.oruto.spi.surface.RetainedSoftwareFrameBase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link PacedWakeupController} and {@link RetainedSoftwareFrameBase} invariants.
final class PacedWakeupAndRetainedFrameTest {
    private static final long SIXTY_HZ_NS = 16_666_667L;

    @Test void pacedWakeupHonorsAllModes() {
        var controller = new PacedWakeupController();
        // ON_DEMAND_VSYNC sleeps until requested.
        assertEquals(-1L, controller.nextWaitTimeoutMillis(0L, true, SIXTY_HZ_NS));
        assertFalse(controller.consumeIfReady(0L, true, SIXTY_HZ_NS));
        assertTrue(controller.requestWakeup());
        assertFalse(controller.requestWakeup());
        assertEquals(0L, controller.nextWaitTimeoutMillis(0L, true, SIXTY_HZ_NS));
        assertFalse(controller.consumeIfReady(0L, false, SIXTY_HZ_NS));
        assertTrue(controller.consumeIfReady(0L, true, SIXTY_HZ_NS));
        assertFalse(controller.isRedrawPending());

        // CAPPED enforces minimum interval between paints.
        controller.setFramePacing(new FramePacingConfig(FramePacingMode.CAPPED, 30, 2));
        long t0 = 10_000_000L;
        assertTrue(controller.requestWakeup());
        assertFalse(controller.consumeIfReady(t0, true, SIXTY_HZ_NS));
        assertTrue(controller.nextWaitTimeoutMillis(t0, true, SIXTY_HZ_NS) > 0L);
        assertTrue(controller.consumeIfReady(t0 + 40_000_000L, true, SIXTY_HZ_NS));
        assertEquals(33_333_333L, controller.compositionIntervalNanos(SIXTY_HZ_NS));

        // CONTINUOUS_VSYNC paints on interval boundaries, deducts elapsed time, and suppresses double-paint.
        controller.setFramePacing(new FramePacingConfig(FramePacingMode.CONTINUOUS_VSYNC, 0, 2));
        long c0 = t0 + 60_000_000L;
        assertTrue(controller.consumeIfReady(c0, true, SIXTY_HZ_NS));
        assertFalse(controller.shouldPaintNow(c0 + 5_000_000L, true, SIXTY_HZ_NS));
        assertEquals(12L, controller.nextWaitTimeoutMillis(c0 + 5_000_000L, true, SIXTY_HZ_NS));
        assertTrue(controller.shouldPaintNow(c0 + SIXTY_HZ_NS, true, SIXTY_HZ_NS));
        assertEquals(0L, controller.nextWaitTimeoutMillis(c0 + SIXTY_HZ_NS, true, SIXTY_HZ_NS));
        assertFalse(controller.consumeIfReady(c0 + 20_000_000L, false, SIXTY_HZ_NS));
    }

    @Test void retainedSoftwareFrameBaseEnforcesLeaseAndDirtyRects() {
        var frame = new TestFrame();
        assertTrue(frame.needsFullRepaint());
        assertEquals(0L, frame.sequence());

        frame.begin(100, 80);
        assertTrue(frame.isLeased());
        assertThrows(IllegalStateException.class, () -> frame.begin(100, 80));
        assertThrows(IllegalArgumentException.class,
                () -> frame.commit(List.of(new IntRect(90, 0, 20, 10))));
        assertThrows(IllegalArgumentException.class,
                () -> frame.commit(List.of(new IntRect(0, 0, 0, 10))));

        long seq1 = frame.commit(List.of(new IntRect(10, 10, 40, 30)));
        assertEquals(1L, seq1);
        assertFalse(frame.isLeased());
        assertFalse(frame.needsFullRepaint());
        assertThrows(IllegalStateException.class, () -> frame.commit(null));

        // Resize forces full repaint; abort preserves prior sequence.
        frame.begin(120, 80);
        assertTrue(frame.needsFullRepaint());
        frame.abort();
        assertFalse(frame.isLeased());
        assertEquals(1L, frame.sequence());

        frame.begin(120, 80);
        assertEquals(2L, frame.commit(null));
    }

    private static final class TestFrame extends RetainedSoftwareFrameBase {
        void begin(int w, int h) { beginLease(w, h); }
        long commit(List<IntRect> rects) { return commitLease(rects); }
        void abort() { abortLease(); }
    }
}
