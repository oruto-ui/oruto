package org.glavo.oruto.core.tests;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.OptimisticSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.task.OptimisticTasks;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.task.UITask;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link OptimisticTasks} and {@link BuildContext#runOptimistic} commit, rollback, and concurrency semantics.
@NotNullByDefault
final class OptimisticTasksTest {
    /// Creates virtual-thread dispatchers draining UI callbacks into {@code uiQueue}.
    private static TaskDispatchers queueDispatchers(ArrayDeque<Runnable> uiQueue) {
        return new TaskDispatchers(
                runnable -> Thread.ofVirtual().start(runnable),
                uiQueue::addLast,
                ProgressDeliveryPolicy.COALESCED_IMMEDIATE
        );
    }

    /// Drains all queued UI callbacks on the writer thread.
    private static void drain(ArrayDeque<Runnable> uiQueue) {
        while (!uiQueue.isEmpty()) {
            uiQueue.removeFirst().run();
        }
    }

    /// Waits briefly until {@code condition} becomes true.
    private static void awaitUntil(java.util.function.BooleanSupplier condition) {
        long deadline = System.nanoTime() + 3_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("Timed out waiting for optimistic task condition");
            }
            Thread.onSpinWait();
        }
    }

    /// Commits matching server confirmation atomically with zero intermediate rollback notifications.
    @Test
    void successCommitsAtomicallyWithoutFlicker() {
        var source = Signal.of(false);
        var optimistic = OptimisticSignal.of(source);
        var uiQueue = new ArrayDeque<Runnable>();
        var gate = new CompletableFuture<Boolean>();
        var seenValues = new ArrayList<Boolean>();
        var contextRef = new AtomicReference<BuildContext>();

        var comp = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                contextRef.set(cx);
                return BoxWidget.create().fixedSize(40f, 20f);
            }
        };

        try (var ui = new UIRuntime(); var observerScope = new EffectScope()) {
            observerScope.effect(() -> seenValues.add(optimistic.get()));
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(comp, Environment.empty().with(TaskDispatchers.KEY, queueDispatchers(uiQueue)));
            ui.commitFrame(1L);

            contextRef.get().runOptimistic(
                    optimistic,
                    _ -> true,
                    _ -> gate.join(),
                    source::set
            );
            assertTrue(optimistic.peek());
            assertTrue(optimistic.isPending());
            assertEquals(List.of(false, true), seenValues);

            gate.complete(true);
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue);

            assertTrue(source.peek());
            assertTrue(optimistic.peek());
            assertFalse(optimistic.isPending());
            assertEquals(List.of(false, true), seenValues,
                    "Matching confirmation must cause zero intermediate rollback or duplicate notification");
        }
    }

    /// Rolls back automatically on failure and delivers unwrapped root cause to onFailure.
    @Test
    void failureRollsBackAndUnwrapsRootCause() {
        var source = Signal.of("server");
        var optimistic = OptimisticSignal.of(source);
        var uiQueue = new ArrayDeque<Runnable>();
        var gate = new CompletableFuture<String>();
        var failureRef = new AtomicReference<Throwable>();

        try (var ui = new UIRuntime(); var scope = new EffectScope()) {
            OptimisticTasks.run(
                    ui, scope, queueDispatchers(uiQueue),
                    optimistic,
                    _ -> "pending",
                    _ -> gate.join(),
                    source::set,
                    failureRef::set
            );
            assertEquals("pending", optimistic.peek());
            assertTrue(optimistic.isPending());

            gate.completeExceptionally(new IllegalStateException("root boom"));
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue);

            assertEquals("server", optimistic.peek());
            assertFalse(optimistic.isPending());
            assertNotNull(failureRef.get());
            assertInstanceOf(IllegalStateException.class, failureRef.get());
            assertEquals("root boom", failureRef.get().getMessage());
        }
    }

    /// Cancellation and component unmount roll back patches cleanly without invoking onSuccess or onFailure.
    @Test
    void cancelAndUnmountRollBackWithoutCallbacks() {
        var source = Signal.of("initial");
        var optimistic = OptimisticSignal.of(source);
        var uiQueue = new ArrayDeque<Runnable>();
        var gate = new CompletableFuture<String>();
        var successes = new AtomicInteger();
        var failures = new AtomicInteger();

        try (var ui = new UIRuntime(); var scope = new EffectScope()) {
            var task = OptimisticTasks.run(
                    ui, scope, queueDispatchers(uiQueue),
                    optimistic,
                    _ -> "cancelled-draft",
                    _ -> gate.join(),
                    v -> { successes.incrementAndGet(); source.set(v); },
                    _ -> failures.incrementAndGet()
            );
            assertEquals("cancelled-draft", optimistic.peek());
            task.cancel();
            drain(uiQueue);
            gate.complete("late");
            awaitUntil(() -> true);
            drain(uiQueue);

            assertEquals("initial", optimistic.peek());
            assertFalse(optimistic.isPending());
            assertEquals(0, successes.get());
            assertEquals(0, failures.get());
        }

        // Unmount rollback while task is in flight.
        var unmountGate = new CompletableFuture<String>();
        var unmountQueue = new ArrayDeque<Runnable>();
        var lateSuccess = new AtomicInteger();
        var lateFailure = new AtomicInteger();
        var unmountContext = new AtomicReference<BuildContext>();
        var comp = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                unmountContext.set(cx);
                return BoxWidget.create().fixedSize(40f, 20f);
            }
        };

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(comp, Environment.empty().with(TaskDispatchers.KEY, queueDispatchers(unmountQueue)));
            ui.commitFrame(1L);
            unmountContext.get().runOptimistic(
                    optimistic,
                    _ -> "in-flight",
                    _ -> unmountGate.join(),
                    v -> { lateSuccess.incrementAndGet(); source.set(v); },
                    _ -> lateFailure.incrementAndGet()
            );
            assertEquals("in-flight", optimistic.peek());

            ui.unmount();
            ui.commitFrame(2L);
            assertEquals("initial", optimistic.peek(), "Unmount must roll back optimistic patch immediately");
            assertFalse(optimistic.isPending());

            unmountGate.complete("too-late");
            drain(unmountQueue);
            assertEquals(0, lateSuccess.get());
            assertEquals(0, lateFailure.get());
        }
    }

    /// Overlapping optimistic mutations preserve succeeding commit while rolling back failing mutation cleanly.
    @Test
    void concurrentMutationsRollbackFailureAndCommitSuccess() {
        var source = Signal.of(List.of("base"));
        var optimistic = OptimisticSignal.of(source);
        var uiQueue = new ArrayDeque<Runnable>();
        var dispatchers = queueDispatchers(uiQueue);
        var firstGate = new CompletableFuture<String>();
        var secondGate = new CompletableFuture<String>();

        try (var ui = new UIRuntime(); var scope = new EffectScope()) {
            OptimisticTasks.run(
                    ui, scope, dispatchers, optimistic,
                    list -> append(list, "first*"),
                    _ -> firstGate.join(),
                    v -> source.set(append(source.peek(), v))
            );
            OptimisticTasks.run(
                    ui, scope, dispatchers, optimistic,
                    list -> append(list, "second*"),
                    _ -> secondGate.join(),
                    v -> source.set(append(source.peek(), v))
            );
            assertEquals(List.of("base", "first*", "second*"), optimistic.peek());
            assertEquals(2, optimistic.pendingCount());

            firstGate.completeExceptionally(new IllegalStateException("fail first"));
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue);
            assertEquals(List.of("base", "second*"), optimistic.peek());
            assertEquals(1, optimistic.pendingCount());

            secondGate.complete("second");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue);
            assertEquals(List.of("base", "second"), source.peek());
            assertEquals(List.of("base", "second"), optimistic.peek());
            assertFalse(optimistic.isPending());
        }
    }

    /// OptimisticTasks.attach handles running tasks as well as already-settled tasks cleanly.
    @Test
    void attachHandlesRunningAndAlreadySettledTasks() {
        var source = Signal.of("start");
        var optimistic = OptimisticSignal.of(source);
        var uiQueue = new ArrayDeque<Runnable>();
        var dispatchers = queueDispatchers(uiQueue);
        var gate = new CompletableFuture<String>();

        try (var ui = new UIRuntime(); var scope = new EffectScope()) {
            var runningTask = UITask.start(ui, scope, dispatchers, _ -> gate.join());
            OptimisticTasks.attach(scope, optimistic, _ -> "attached-pending", runningTask, source::set, null);
            assertEquals("attached-pending", optimistic.peek());
            assertTrue(optimistic.isPending());

            gate.complete("done");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue);
            assertEquals("done", source.peek());
            assertFalse(optimistic.isPending());

            // Already succeeded task does not linger a patch.
            var succeeded = UITask.start(ui, scope, dispatchers, _ -> "already-done");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue);
            var applied = new AtomicReference<String>();
            OptimisticTasks.attach(scope, optimistic, _ -> "never-seen", succeeded, applied::set, null);
            assertEquals(0, optimistic.pendingCount());
            assertEquals("already-done", applied.get());

            // Already failed task invokes onFailure immediately with zero pending patches.
            var failed = UITask.start(ui, scope, dispatchers, _ -> { throw new IllegalStateException("already-failed"); });
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue);
            var errRef = new AtomicReference<Throwable>();
            OptimisticTasks.attach(scope, optimistic, _ -> "never-seen", failed, null, errRef::set);
            assertEquals(0, optimistic.pendingCount());
            assertNotNull(errRef.get());
            assertEquals("already-failed", errRef.get().getMessage());
        }
    }

    /// Appends {@code item} to a new immutable list copy.
    private static List<String> append(List<String> list, String item) {
        var copy = new ArrayList<>(list);
        copy.add(item);
        return List.copyOf(copy);
    }
}
