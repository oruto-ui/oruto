package org.glavo.oruto.scene.tests;

import org.glavo.oruto.scene.raster.RasterWorkers;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

/// Synchronous handoff, availability and failure behavior of the shared raster helpers.
@Timeout(30)
@NotNullByDefault
class RasterWorkersTest {
    /// A helper failure reaches the caller only after the lanes finish. The slot remains reusable.
    @Test
    void failure() {
        var exception = new IllegalStateException("test");
        var completed = new AtomicInteger();
        var group = new RasterWorkers(2, lane -> {
            completed.incrementAndGet();
            if (lane == 1) throw exception;
        });
        assertSame(exception, assertThrows(IllegalStateException.class, () -> group.run(2)));
        assertEquals(2, completed.get());
        group.run(1);
        assertEquals(3, completed.get());
        assertThrows(IllegalArgumentException.class, () -> new RasterWorkers(0, lane -> {}));
    }

    /// A nested, independent renderer can finish with only its caller while a helper is busy.
    @Test
    void busySlot() {
        var called = new AtomicInteger();
        var nested = new RasterWorkers(2, lane -> called.incrementAndGet());
        var done = new CountDownLatch(1);
        var outer = new RasterWorkers(2, lane -> {
            if (lane == 0) {
                nested.run(2);
                done.countDown();
            } else {
                try {
                    done.await();
                } catch (InterruptedException ex) {
                    throw new AssertionError(ex);
                }
            }
        });
        outer.run(2);
        assertEquals(1, called.get());
        nested.run(2);
        assertEquals(3, called.get());
    }

    /// An interrupted owner cannot return while another thread still uses the frame.
    @Test
    void interruptedCaller() {
        var completed = new AtomicInteger();
        var group = new RasterWorkers(4, lane -> {
            if (lane == 0) Thread.currentThread().interrupt();
            completed.incrementAndGet();
        });
        try {
            group.run(4);
            assertEquals(4, completed.get());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
