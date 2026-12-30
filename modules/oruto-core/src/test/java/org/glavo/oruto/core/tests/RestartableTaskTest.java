package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.RestartableTask;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.task.UITaskState;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/// Tests Slice 108B {@link RestartableTask} latest-request-wins isolation and scope cleanup.
@NotNullByDefault
@Timeout(10)
final class RestartableTaskTest {
    private static void drain(ConcurrentLinkedQueue<Runnable> queue) {
        Runnable r;
        while ((r = queue.poll()) != null) r.run();
    }

    @Test
    void restartCancelsSupersedesRun1AndRetainsPreviousValueWhenRequested() throws Exception {
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();
             var ui = new UIRuntime();
             var scope = new EffectScope()) {
            var dispatchers = new TaskDispatchers(exec, uiQueue::add, ProgressDeliveryPolicy.COALESCED_IMMEDIATE);

            var task = new RestartableTask<String>(ui, scope, dispatchers);

            // Seed initial value with Run 0.
            var run0 = task.restart(cx -> "initial");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (task.stateSignal().peek() == UITaskState.RUNNING && System.nanoTime() < deadline) {
                drain(uiQueue);
                Thread.sleep(1);
            }
            drain(uiQueue);
            assertEquals("initial", task.valueSignal().peek());
            assertEquals(UITaskState.SUCCEEDED, run0.state());

            // Start slow Run 1 with retainPreviousValue=true.
            var run1Entered = new CountDownLatch(1);
            var run1Exited = new CountDownLatch(1);
            task.restart(cx -> {
                run1Entered.countDown();
                try {
                    new CountDownLatch(1).await();
                    return "stale-run1";
                } finally {
                    run1Exited.countDown();
                }
            }, ProgressDeliveryPolicy.COALESCED_IMMEDIATE, true, true);
            assertTrue(run1Entered.await(5, TimeUnit.SECONDS));
            assertEquals("initial", task.valueSignal().peek(), "retainPreviousValue=true must keep previous value visible");

            // Immediately supersede with fast Run 2.
            task.restart(cx -> "fresh-run2", ProgressDeliveryPolicy.COALESCED_IMMEDIATE, true, true);
            assertTrue(run1Exited.await(5, TimeUnit.SECONDS), "Superseded Run 1 must be cancelled and interrupted");

            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (task.stateSignal().peek() == UITaskState.RUNNING && System.nanoTime() < deadline) {
                drain(uiQueue);
                Thread.sleep(1);
            }
            drain(uiQueue);
            assertEquals(UITaskState.SUCCEEDED, task.stateSignal().peek());
            assertEquals("fresh-run2", task.valueSignal().peek());
        }
    }

    @Test
    void closingScopeCancelsInFlightRestartableTask() throws Exception {
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        var entered = new CountDownLatch(1);
        var exited = new CountDownLatch(1);
        var uiMutationsAfterClose = new AtomicInteger();

        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();
             var ui = new UIRuntime()) {
            var scope = new EffectScope();
            var dispatchers = new TaskDispatchers(exec, uiQueue::add, ProgressDeliveryPolicy.COALESCED_IMMEDIATE);

            var task = new RestartableTask<String>(ui, scope, dispatchers);
            scope.effect(() -> {
                if (task.valueSignal().get() != null) uiMutationsAfterClose.incrementAndGet();
            });
            task.restart(cx -> {
                entered.countDown();
                try {
                    new CountDownLatch(1).await();
                    return "never";
                } finally {
                    exited.countDown();
                }
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            scope.close();
            assertTrue(exited.await(5, TimeUnit.SECONDS));
            drain(uiQueue);
            assertEquals(0, uiMutationsAfterClose.get());
        }
    }
}
