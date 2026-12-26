package org.glavo.oruto.spi.tests;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.spi.resource.ConsumerId;
import org.glavo.oruto.spi.resource.FrameExecutionState;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceKind;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.resource.ResourceLivenessState;
import org.glavo.oruto.spi.resource.ResourceOwnership;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Independently exercises logical, consumer and device holds.
@NotNullByDefault
final class ResourceLifecycleTrackerTest {
    /// Primary window.
    private static final ConsumerId WINDOW = new ConsumerId(1);
    /// Second local target.
    private static final ConsumerId POPUP = new ConsumerId(2);
    /// Streaming session.
    private static final ConsumerId REMOTE = new ConsumerId(3);
    /// Main queue.
    private static final QueueKey GPU = new QueueKey(1, 0);
    /// Image and font IDs may overlap.
    private static final ResourceKey IMAGE = ResourceKey.of(new ImageResourceId(1));
    /// Font namespace.
    private static final ResourceKey FONT = ResourceKey.of(new FontResourceId(1));
    /// Independent registration for each test.
    private final ResourceLifecycleTracker tracker = new ResourceLifecycleTracker();

    /// Re-registration starts a new lifetime with its own release action.
    @Test
    void ownershipAndReuse() {
        var owned = new AtomicInteger();
        var borrowed = new AtomicInteger();
        tracker.registerOwned(IMAGE, owned::incrementAndGet);
        tracker.registerBorrowed(FONT, borrowed::incrementAndGet);
        assertEquals(ResourceOwnership.OWNED, tracker.resourceOwnership(IMAGE));
        assertEquals(ResourceOwnership.BORROWED, tracker.resourceOwnership(FONT));
        assertThrows(IllegalStateException.class, () -> tracker.registerOwned(FONT, owned::incrementAndGet));
        assertThrows(IllegalStateException.class, () -> tracker.unpin(IMAGE));
        assertEquals(2, tracker.activeResourceCount());
        assertEquals(2, tracker.collectReclaimable());
        assertEquals(0, tracker.collectReclaimable());
        assertEquals(1, owned.get());
        assertEquals(1, borrowed.get());
        assertEquals(ResourceLivenessState.RECLAIMED, tracker.resourceState(FONT));
        assertThrows(IllegalStateException.class, () -> tracker.pin(FONT));
        tracker.registerBorrowed(IMAGE, borrowed::incrementAndGet);
        assertEquals(ResourceOwnership.BORROWED, tracker.resourceOwnership(IMAGE));
        assertEquals(1, tracker.collectReclaimable());
        assertEquals(2, borrowed.get());
        assertEquals(3, tracker.totalReclaimedCount());
        assertEquals(0, tracker.activeResourceCount());
    }

    /// Shared pins survive an atomic scene swap. Cache pins are independent.
    @Test
    void scenePinTransfer() {
        var next = new ResourceKey(ResourceKind.CUSTOM, 7);
        tracker.registerOwned(IMAGE, () -> {});
        tracker.registerOwned(FONT, () -> {});
        tracker.registerOwned(next, () -> {});
        tracker.pin(IMAGE);
        tracker.replaceScenePins(Set.of(), Set.of(IMAGE, FONT));
        tracker.replaceScenePins(Set.of(IMAGE, FONT), Set.of(FONT, next));
        assertEquals(0, tracker.collectReclaimable());
        tracker.unpin(IMAGE);
        assertEquals(1, tracker.collectReclaimable());
        assertEquals(ResourceLivenessState.ACTIVE, tracker.resourceState(FONT));
        assertThrows(IllegalStateException.class,
                () -> tracker.replaceScenePins(Set.of(FONT), Set.of(IMAGE, next)));
        tracker.replaceScenePins(Set.of(FONT, next), Set.of());
        assertEquals(2, tracker.collectReclaimable());
    }

    /// Each independent barrier can keep the same allocation alive.
    @Test
    void threeGates() {
        tracker.registerOwned(IMAGE, () -> {});
        tracker.pin(IMAGE);
        assertEquals(0, tracker.collectReclaimable());
        tracker.applyFrameLease(WINDOW, 1, Set.of(IMAGE));
        tracker.unpin(IMAGE);
        assertEquals(0, tracker.collectReclaimable());
        assertEquals(1, tracker.pendingReclamationCount());
        assertEquals(FrameExecutionState.APPLIED, tracker.frameState(WINDOW, 1));
        tracker.markFrameSubmitted(WINDOW, 1, GPU, 20);
        assertEquals(FrameExecutionState.SUBMITTED, tracker.frameState(WINDOW, 1));
        tracker.markFramePresented(WINDOW, 1);
        assertEquals(FrameExecutionState.PRESENTED, tracker.frameState(WINDOW, 1));
        tracker.signalQueueFence(GPU, 19);
        assertEquals(ResourceLivenessState.PENDING_RECLAMATION, tracker.resourceState(IMAGE));
        assertEquals(0, tracker.collectReclaimable());
        tracker.signalQueueFence(GPU, 20);
        assertEquals(ResourceLivenessState.RECLAIMABLE, tracker.resourceState(IMAGE));
        assertEquals(1, tracker.collectReclaimable());
    }

    /// Invalid transitions never release another frame's lease.
    @Test
    void supersessionAndAbort() {
        tracker.registerBorrowed(IMAGE, () -> {});
        assertNull(tracker.frameState(WINDOW, 0));
        tracker.applyFrameLease(WINDOW, 0, Set.of(IMAGE, FONT));
        assertThrows(IllegalStateException.class, () -> tracker.applyFrameLease(WINDOW, 0, Set.of()));
        assertThrows(IllegalStateException.class, () -> tracker.markFramePresented(WINDOW, 0));
        assertThrows(IllegalArgumentException.class, () -> tracker.markFrameSubmitted(WINDOW, 0, GPU, -1));
        tracker.markFrameSuperseded(WINDOW, 0);
        assertEquals(FrameExecutionState.SUPERSEDED, tracker.frameState(WINDOW, 0));
        assertEquals(ResourceLivenessState.RECLAIMABLE, tracker.resourceState(IMAGE));
        tracker.applyFrameLease(WINDOW, 1, Set.of(IMAGE));
        assertThrows(IllegalStateException.class, () -> tracker.markFrameAborted(WINDOW, 0));
        tracker.markFrameSubmitted(WINDOW, 1, GPU, 3);
        assertThrows(IllegalStateException.class, () -> tracker.markFrameSuperseded(WINDOW, 1));
        tracker.markFrameAborted(WINDOW, 1);
        assertEquals(FrameExecutionState.ABORTED, tracker.frameState(WINDOW, 1));
        assertEquals(0, tracker.collectReclaimable());
        tracker.signalQueueFence(GPU, 3);
        assertEquals(1, tracker.collectReclaimable());
    }

    /// Session disconnect revokes every pending frame but leaves other consumers untouched.
    @Test
    void independentConsumers() {
        var other = new QueueKey(1, 1);
        tracker.registerBorrowed(IMAGE, () -> {});
        tracker.applyFrameLease(WINDOW, 1, Set.of(IMAGE));
        tracker.applyFrameLease(POPUP, 1, Set.of(IMAGE));
        tracker.applyFrameLease(REMOTE, 1, Set.of(IMAGE));
        tracker.applyFrameLease(REMOTE, 2, Set.of(IMAGE));
        tracker.markFrameSubmitted(WINDOW, 1, GPU, 10);
        tracker.markFrameSubmitted(POPUP, 1, other, 4);
        tracker.markFramePresented(WINDOW, 1);
        tracker.signalQueueFence(GPU, 100);
        tracker.disconnectConsumer(REMOTE);
        assertEquals(FrameExecutionState.ABORTED, tracker.frameState(REMOTE, 1));
        assertEquals(FrameExecutionState.ABORTED, tracker.frameState(REMOTE, 2));
        assertEquals(FrameExecutionState.SUBMITTED, tracker.frameState(POPUP, 1));
        tracker.markFramePresented(POPUP, 1);
        assertEquals(0, tracker.collectReclaimable());
        tracker.signalQueueFence(other, 4);
        assertEquals(1, tracker.collectReclaimable());
    }

    /// The highest usage and completion values win despite out-of-order notifications.
    @Test
    void monotonicFences() {
        tracker.registerOwned(IMAGE, () -> {});
        for (long fence : new long[]{19, 7}) {
            tracker.applyFrameLease(WINDOW, fence, Set.of(IMAGE));
            tracker.markFrameSubmitted(WINDOW, fence, GPU, fence);
            tracker.markFramePresented(WINDOW, fence);
        }
        tracker.signalQueueFence(GPU, 7);
        assertEquals(0, tracker.collectReclaimable());
        tracker.signalQueueFence(GPU, 19);
        tracker.signalQueueFence(GPU, 4);
        tracker.applyFrameLease(WINDOW, 20, Set.of(IMAGE));
        tracker.markFrameSubmitted(WINDOW, 20, GPU, 17);
        tracker.disconnectConsumer(WINDOW);
        assertEquals(1, tracker.collectReclaimable());
    }

    /// Old queues cease blocking after loss. New queues retain their own fence domains.
    @Test
    void lossAndHibernation() {
        var replacement = new QueueKey(2, 0);
        tracker.registerOwned(IMAGE, () -> {});
        tracker.registerOwned(FONT, () -> {});
        tracker.applyFrameLease(WINDOW, 1, Set.of(IMAGE, FONT));
        tracker.markFrameSubmitted(WINDOW, 1, GPU, 99);
        tracker.applyFrameLease(WINDOW, 2, Set.of(IMAGE, FONT));
        tracker.markFrameSubmitted(WINDOW, 2, new QueueKey(1, 1), 80);
        tracker.applyFrameLease(WINDOW, 3, Set.of(FONT));
        tracker.markFrameSubmitted(WINDOW, 3, replacement, 1);
        tracker.invalidateDevice(1);
        assertEquals(0, tracker.collectReclaimable());
        tracker.disconnectConsumer(WINDOW);
        tracker.applyFrameLease(WINDOW, 1, Set.of(IMAGE));
        tracker.markFrameSubmitted(WINDOW, 1, GPU, 100);
        tracker.markFrameAborted(WINDOW, 1);
        assertEquals(1, tracker.collectReclaimable());
        assertEquals(ResourceLivenessState.PENDING_RECLAMATION, tracker.resourceState(FONT));
        tracker.invalidateDevice(2);
        assertEquals(1, tracker.collectReclaimable());
    }

    /// A failed or reentrant callback cannot re-collect a claimed lifetime.
    @Test
    void callbackFailure() {
        var releases = new AtomicInteger();
        var failure = new IllegalArgumentException("External release failed");
        tracker.registerBorrowed(IMAGE, () -> {
            assertFalse(Thread.holdsLock(tracker));
            assertEquals(ResourceLivenessState.RECLAIMED, tracker.resourceState(IMAGE));
            assertEquals(0, tracker.collectReclaimable());
            releases.incrementAndGet();
            throw failure;
        });
        tracker.registerOwned(FONT, releases::incrementAndGet);
        assertSame(failure, assertThrows(IllegalArgumentException.class, tracker::collectReclaimable));
        assertEquals(2, releases.get());
        assertEquals(2, tracker.totalReclaimedCount());
        assertEquals(0, tracker.collectReclaimable());
    }

    /// Concurrent collection and consumer disconnect still yield one final release.
    @Test
    void concurrentConsumers() throws Exception {
        var releases = new AtomicInteger();
        tracker.registerOwned(IMAGE, releases::incrementAndGet);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 1; i <= 32; i++) {
                tracker.applyFrameLease(new ConsumerId(i), 0, Set.of(IMAGE));
            }
            var tasks = new ArrayList<Future<Integer>>();
            for (int i = 1; i <= 32; i++) {
                ConsumerId id = new ConsumerId(i);
                tasks.add(pool.submit(() -> {
                    tracker.disconnectConsumer(id);
                    return tracker.collectReclaimable();
                }));
            }
            int collected = 0;
            for (var task : tasks) collected += task.get();
            assertEquals(1, collected);
            assertEquals(1, releases.get());
        }
    }

    /// Evicts oldest reclaimed ownership records once the bounded history limit is exceeded.
    @Test
    void boundsReclaimedHistory() {
        var first = new ResourceKey(ResourceKind.IMAGE, 1);
        tracker.registerOwned(first, () -> {});
        assertEquals(1, tracker.collectReclaimable());
        for (long i = 2; i <= 4200; i++) {
            tracker.registerOwned(new ResourceKey(ResourceKind.IMAGE, i), () -> {});
        }
        assertEquals(4199, tracker.collectReclaimable());
        assertThrows(IllegalStateException.class, () -> tracker.resourceState(first));
    }
}
