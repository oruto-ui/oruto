package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.task.UITask;
import org.glavo.oruto.core.task.UITaskState;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/// Comprehensive tests for Slice 108B {@link UITask} lifecycle, cancellation, coalescing, and throttling.
@NotNullByDefault
@Timeout(10)
final class UITaskTest {
    private static void drain(ConcurrentLinkedQueue<Runnable> queue) {
        Runnable next;
        while ((next = queue.poll()) != null) {
            next.run();
        }
    }

    @Test
    void normalLifecycleCommitsTerminalStateAtomically() throws Exception {
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();
             var ui = new UIRuntime();
             var scope = new EffectScope()) {
            var dispatchers = new TaskDispatchers(exec, uiQueue::add, ProgressDeliveryPolicy.COALESCED_IMMEDIATE);
            var done = new CountDownLatch(1);
            var task = UITask.start(ui, scope, dispatchers, cx -> {
                cx.updateProgress(1, 2);
                cx.updateMessage("Halfway");
                done.countDown();
                return "OK";
            });

            var tornObserved = new AtomicBoolean();
            var states = new ArrayList<UITaskState>();
            scope.effect(() -> {
                var st = task.stateSignal().get();
                var run = task.runningSignal().get();
                var val = task.valueSignal().get();
                states.add(st);
                if (st == UITaskState.SUCCEEDED && (run || !"OK".equals(val))) {
                    tornObserved.set(true);
                }
            });

            assertTrue(done.await(5, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (task.state() == UITaskState.RUNNING && System.nanoTime() < deadline) {
                drain(uiQueue);
                Thread.sleep(1);
            }
            drain(uiQueue);

            assertFalse(tornObserved.get(), "Terminal state, running=false, and value must update atomically");
            assertEquals(UITaskState.SUCCEEDED, task.state());
            assertEquals("OK", task.valueSignal().peek());
            assertEquals("Halfway", task.messageSignal().peek());
            assertEquals(0.5, task.progressSignal().peek(), 1e-6);
            assertEquals("OK", task.completion().toCompletableFuture().get(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void failureLifecycleRecordsException() throws Exception {
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();
             var ui = new UIRuntime();
             var scope = new EffectScope()) {
            var dispatchers = new TaskDispatchers(exec, uiQueue::add, ProgressDeliveryPolicy.COALESCED_IMMEDIATE);
            var boom = new IllegalStateException("boom");
            var task = UITask.start(ui, scope, dispatchers, cx -> { throw boom; });

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (task.state() == UITaskState.RUNNING && System.nanoTime() < deadline) {
                drain(uiQueue);
                Thread.sleep(1);
            }
            drain(uiQueue);
            assertEquals(UITaskState.FAILED, task.state());
            assertFalse(task.runningSignal().peek());
            assertSame(boom, task.exceptionSignal().peek());
        }
    }

    @Test
    void cancelInterruptsBlockingWorkerAndDiscardsStaleResult() throws Exception {
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();
             var ui = new UIRuntime();
             var scope = new EffectScope()) {
            var dispatchers = new TaskDispatchers(exec, uiQueue::add, ProgressDeliveryPolicy.COALESCED_IMMEDIATE);
            var entered = new CountDownLatch(1);
            var exited = new CountDownLatch(1);
            var task = UITask.start(ui, scope, dispatchers, cx -> {
                entered.countDown();
                try {
                    new CountDownLatch(1).await();
                    return "STALE";
                } finally {
                    exited.countDown();
                }
            });

            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertTrue(task.cancel());
            assertTrue(exited.await(5, TimeUnit.SECONDS), "Interrupt-on-cancel must wake blocking worker promptly");
            drain(uiQueue);

            assertEquals(UITaskState.CANCELLED, task.state());
            assertNull(task.valueSignal().peek());
            assertTrue(task.completion().toCompletableFuture().isCancelled());
        }
    }

    @Test
    void interruptOnCancelFalseSetsTokenWithoutInterruptingWorker() throws Exception {
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();
             var ui = new UIRuntime();
             var scope = new EffectScope()) {
            var dispatchers = new TaskDispatchers(exec, uiQueue::add, ProgressDeliveryPolicy.COALESCED_IMMEDIATE);
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var interrupted = new AtomicBoolean();
            var exited = new CountDownLatch(1);

            var task = UITask.start(ui, scope, dispatchers, cx -> {
                entered.countDown();
                try {
                    release.await();
                } catch (InterruptedException _) {
                    interrupted.set(true);
                } finally {
                    exited.countDown();
                }
                return "IGNORED";
            }, ProgressDeliveryPolicy.COALESCED_IMMEDIATE, false);

            assertTrue(entered.await(5, TimeUnit.SECONDS));
            task.cancel();
            assertTrue(task.isCancelled());
            assertFalse(interrupted.get(), "Worker thread must not be interrupted when interruptOnCancel=false");
            release.countDown();
            assertTrue(exited.await(5, TimeUnit.SECONDS));
            drain(uiQueue);
            assertEquals(UITaskState.CANCELLED, task.state());
            assertNull(task.valueSignal().peek());
        }
    }

    @Test
    void highFrequencyProgressCoalescesToAtMostOneQueuedDispatch() throws Exception {
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        try (ExecutorService exec = Executors.newSingleThreadExecutor();
             var ui = new UIRuntime();
             var scope = new EffectScope()) {
            var maxQueued = new AtomicLong();
            var dispatchers = new TaskDispatchers(exec, r -> {
                uiQueue.add(r);
                maxQueued.accumulateAndGet(uiQueue.size(), Math::max);
            }, ProgressDeliveryPolicy.COALESCED_IMMEDIATE);

            var workerDone = new CountDownLatch(1);
            var task = UITask.start(ui, scope, dispatchers, cx -> {
                for (int i = 1; i <= 100_000; i++) {
                    cx.updateProgress(i, 100_000);
                    if (i == 50_000) cx.updateMessage("Midway");
                }
                workerDone.countDown();
                return 42;
            });

            assertTrue(workerDone.await(5, TimeUnit.SECONDS));
            Thread.sleep(20);
            assertTrue(uiQueue.size() <= 2, "Expected <= 2 queued runnables (1 coalesced progress + 1 terminal), got " + uiQueue.size());
            drain(uiQueue);
            assertEquals(UITaskState.SUCCEEDED, task.state());
            assertEquals(42, task.valueSignal().peek());
            assertEquals(1.0, task.progressSignal().peek(), 1e-6);
            assertEquals(100_000.0, task.workDoneSignal().peek(), 1e-6);
            assertEquals("Midway", task.messageSignal().peek(), "Message must not be overwritten by later progress updates");
        }
    }

    @Test
    void framePacedPolicyCommitsAtMostOncePerFrameAndIdlesWhenSettled() throws Exception {
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();
             var ui = new UIRuntime();
             var scope = new EffectScope()) {
            var dispatchers = new TaskDispatchers(exec, uiQueue::add, ProgressDeliveryPolicy.FRAME_PACED);
            var reported = new CountDownLatch(1);
            var allowFinish = new CountDownLatch(1);

            var task = UITask.start(ui, scope, dispatchers, cx -> {
                cx.updateProgress(10, 100);
                cx.updateProgress(20, 100);
                cx.updateProgress(30, 100);
                reported.countDown();
                allowFinish.await();
                return "DONE";
            });

            var progressChanges = new ArrayList<Double>();
            scope.effect(() -> progressChanges.add(task.progressSignal().get()));
            assertTrue(reported.await(5, TimeUnit.SECONDS));
            Thread.sleep(20);
            drain(uiQueue);
            // Progress has been scheduled onto the frame ticker but NOT committed before a frame tick.
            assertEquals(-1.0, task.progressSignal().peek(), 1e-6);
            assertTrue(ui.hasPendingWork(), "Frame-paced update should request one frame");

            ui.commitFrame(16_000_000L);
            assertEquals(0.3, task.progressSignal().peek(), 1e-6);
            assertFalse(ui.hasPendingWork(), "Once drained, frame ticker must remain idle (Zero Idle Cost)");

            allowFinish.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (task.state() == UITaskState.RUNNING && System.nanoTime() < deadline) {
                drain(uiQueue);
                Thread.sleep(1);
            }
            drain(uiQueue);
            assertEquals(UITaskState.SUCCEEDED, task.state());
            assertFalse(ui.hasPendingWork(), "Settled task must leave zero pending frame work");
        }
    }

    @Test
    void minIntervalThrottlesIntermediateUpdatesAndFlushesOnCompletion() throws Exception {
        var nowNanos = new AtomicLong(1_000_000_000L);
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();
             var ui = new UIRuntime();
             var scope = new EffectScope()) {
            ui.setMonotonicClock(nowNanos::get);
            var dispatchers = new TaskDispatchers(exec, uiQueue::add,
                    ProgressDeliveryPolicy.minInterval(Duration.ofMillis(100)));

            var step1 = new CountDownLatch(1);
            var step2 = new CountDownLatch(1);
            var proceed2 = new CountDownLatch(1);
            var proceedEnd = new CountDownLatch(1);

            var task = UITask.start(ui, scope, dispatchers, cx -> {
                cx.updateProgress(25, 100);
                step1.countDown();
                proceed2.await();
                cx.updateProgress(50, 100);
                step2.countDown();
                proceedEnd.await();
                cx.updateProgress(100, 100);
                return "FINISHED";
            });

            assertTrue(step1.await(5, TimeUnit.SECONDS));
            Thread.sleep(10);
            drain(uiQueue);
            assertEquals(0.25, task.progressSignal().peek(), 1e-6);

            // Advance clock by only 20ms (< 100ms): update must be deferred.
            nowNanos.addAndGet(Duration.ofMillis(20).toNanos());
            proceed2.countDown();
            assertTrue(step2.await(5, TimeUnit.SECONDS));
            Thread.sleep(10);
            drain(uiQueue);
            assertEquals(0.25, task.progressSignal().peek(), 1e-6, "Second update within minInterval must be throttled");

            // Terminal completion flushes final progress immediately without waiting for remaining 80ms.
            proceedEnd.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (task.state() == UITaskState.RUNNING && System.nanoTime() < deadline) {
                drain(uiQueue);
                Thread.sleep(1);
            }
            drain(uiQueue);
            assertEquals(UITaskState.SUCCEEDED, task.state());
            assertEquals(1.0, task.progressSignal().peek(), 1e-6);
        }
    }
}
