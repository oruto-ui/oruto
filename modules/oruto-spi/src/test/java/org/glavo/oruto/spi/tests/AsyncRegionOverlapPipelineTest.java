package org.glavo.oruto.spi.tests;

import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.surface.AsyncSoftwareRegionRing;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SoftwareRegion;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Deterministic tests for {@link AsyncSoftwareRegionRing} overlap, backpressure, drain,
/// abort-on-close, and async failure propagation.
@NotNullByDefault
final class AsyncRegionOverlapPipelineTest {
    /// Proves with deterministic barriers that acquiring and writing region N+1 overlaps
    /// concurrently with consuming region N, and that slot N+2 applies backpressure until N completes.
    @Test
    void overlapsRasterizationWithInFlightTransferAndAppliesBackpressure() throws Exception {
        var region0Started = new CountDownLatch(1);
        var releaseRegion0 = new CountDownLatch(1);
        var consumedOrder = Collections.synchronizedList(new ArrayList<Integer>());

        try (var ring = new AsyncSoftwareRegionRing(2, 4096, SoftwarePixelLayout.RGBA8_UNORM,
                (bounds, pixels, stride, layout) -> {
                    int tag = pixels.get(ValueLayout.JAVA_INT, 0);
                    if (tag == 0) {
                        region0Started.countDown();
                        assertTrue(releaseRegion0.await(5, TimeUnit.SECONDS));
                    }
                    consumedOrder.add(tag);
                }, "test-overlap-ring")) {
            assertEquals(2, ring.slotCount());

            // Submit region 0; worker picks it up and blocks inside consumer.
            SoftwareRegion r0 = Objects.requireNonNull(ring.acquire(new IntRect(0, 0, 32, 32)));
            r0.pixels().set(ValueLayout.JAVA_INT, 0, 0);
            r0.present();
            r0.close(); // close after present is a no-op.
            assertTrue(region0Started.await(5, TimeUnit.SECONDS));

            // Acquire & fill region 1 while region 0 is STILL blocked inside consumer (proves overlap!).
            SoftwareRegion r1 = Objects.requireNonNull(ring.acquire(new IntRect(32, 0, 32, 32)));
            r1.pixels().set(ValueLayout.JAVA_INT, 0, 1);
            r1.present();
            r1.close();
            assertEquals(2, ring.inFlightCount());

            // Attempting to acquire region 2 must block until region 0 is released.
            var region2Acquired = new CountDownLatch(1);
            var error = new AtomicReference<Throwable>();
            Thread writer2 = Thread.ofPlatform().start(() -> {
                try {
                    SoftwareRegion r2 = Objects.requireNonNull(ring.acquire(new IntRect(64, 0, 32, 32)));
                    r2.pixels().set(ValueLayout.JAVA_INT, 0, 2);
                    region2Acquired.countDown();
                    r2.present();
                    r2.close();
                } catch (Throwable t) {
                    error.set(t);
                }
            });

            // Region 2 must remain blocked while both slots are occupied.
            assertFalse(region2Acquired.await(80, TimeUnit.MILLISECONDS));

            // Release region 0 -> frees slot -> region 2 unblocks and finishes -> drain completes all 3 in FIFO order.
            releaseRegion0.countDown();
            assertTrue(region2Acquired.await(5, TimeUnit.SECONDS));
            writer2.join(5000);
            assertNull(error.get());

            ring.drain();
            assertEquals(0, ring.inFlightCount());
            assertEquals(List.of(0, 1, 2), consumedOrder);
        }
    }

    /// Closing a lease without calling present() discards it and immediately returns the slot to the free pool.
    @Test
    void closeWithoutPresentImmediatelyReleasesSlot() {
        var calls = new AtomicInteger();
        try (var ring = new AsyncSoftwareRegionRing(2, 4096, SoftwarePixelLayout.RGBA8_UNORM,
                (b, p, s, l) -> calls.incrementAndGet())) {
            SoftwareRegion aborted = Objects.requireNonNull(ring.acquire(new IntRect(0, 0, 8, 8)));
            aborted.close();
            aborted.close(); // idempotent.
            assertEquals(0, ring.inFlightCount());
            assertEquals(0, calls.get());

            SoftwareRegion next = Objects.requireNonNull(ring.acquire(new IntRect(8, 0, 8, 8)));
            next.present();
            next.close();
            ring.drain();
            assertEquals(1, calls.get());
        }
    }

    /// Async consumer failure is propagated promptly by drain() and subsequent acquire() without hanging.
    @Test
    void propagatesAsyncFailureWithoutHanging() {
        try (var ring = new AsyncSoftwareRegionRing(2, 4096, SoftwarePixelLayout.RGBA8_UNORM,
                (b, p, s, l) -> { throw new IllegalStateException("SPI DMA error"); })) {
            SoftwareRegion r = Objects.requireNonNull(ring.acquire(new IntRect(0, 0, 8, 8)));
            r.present();
            r.close();

            var ex = assertThrows(IllegalStateException.class, ring::drain);
            assertEquals("SPI DMA error", ex.getMessage());
            assertThrows(IllegalStateException.class, () -> ring.acquire(new IntRect(0, 0, 8, 8)));
        }
    }

    /// Single-slot mode executes synchronously without spawning a worker thread.
    @Test
    void singleSlotModeRunsSynchronously() {
        var caller = Thread.currentThread();
        var consumerThread = new AtomicReference<Thread>();
        try (var ring = new AsyncSoftwareRegionRing(1, 4096, SoftwarePixelLayout.RGBA8_UNORM,
                (b, p, s, l) -> consumerThread.set(Thread.currentThread()))) {
            SoftwareRegion r = Objects.requireNonNull(ring.acquire(new IntRect(0, 0, 16, 16)));
            r.present();
            r.close();
            assertSame(caller, consumerThread.get());
            assertEquals(0, ring.inFlightCount());
            ring.drain();
        }
    }
}
