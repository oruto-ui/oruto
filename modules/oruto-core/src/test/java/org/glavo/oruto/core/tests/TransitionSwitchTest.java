package org.glavo.oruto.core.tests;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.TransitionSwitch;
import org.glavo.oruto.core.widgets.TransitionSwitchController;
import org.glavo.oruto.core.widgets.TransitionSwitchWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link TransitionSwitch}, {@link TransitionSwitchController}, and {@link SwitchWidget#deferred}.
@NotNullByDefault
final class TransitionSwitchTest {
    /// Shows initialLoading before first resolution, then keeps Branch A mounted and interactive while loading B.
    @Test
    void keepsPreviousInteractiveWhileLoadingNext() {
        var selector = Signal.of("A");
        var controller = new TransitionSwitchController();
        var uiQueue = new ArrayDeque<Runnable>();
        var pendingByKey = new ConcurrentHashMap<String, CompletableFuture<String>>();
        var clickCount = new AtomicInteger();

        // Execute loaders on virtual threads so blocking join() never stalls the UI test thread.
        var dispatchers = new TaskDispatchers(
                runnable -> Thread.ofVirtual().start(runnable),
                uiQueue::addLast,
                ProgressDeliveryPolicy.COALESCED_IMMEDIATE
        );

        @SuppressWarnings("unchecked")
        var switcher = (TransitionSwitchWidget<String, String>) TransitionSwitch.of(
                        selector,
                        (key, _) -> pendingByKey.computeIfAbsent(key, _ -> new CompletableFuture<>()).join(),
                        (key, data) -> Box.create().fixedSize(120f, 40f).testTag(key + ":" + data)
                                .onPointer(EventPhase.AT_TARGET, cx -> {
                                    if (cx.event().action() == PointerAction.DOWN) clickCount.incrementAndGet();
                                }))
                .controller(controller)
                .initialLoading(() -> Box.create().fixedSize(120f, 40f).testTag("loading"))
                .materialize();

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(switcher, Environment.empty().with(TaskDispatchers.KEY, dispatchers));
            ui.commitFrame(1_000_000L);
            drainQueue(uiQueue, ui, 2_000_000L);

            assertEquals("loading", switcher.currentContent().testTag());
            assertTrue(controller.isPending().peek());
            assertFalse(controller.hasContent().peek());

            awaitUntil(() -> pendingByKey.containsKey("A"));
            pendingByKey.get("A").complete("dataA");
            awaitUntil(() -> !uiQueue.isEmpty());
            drainQueue(uiQueue, ui, 3_000_000L);

            Widget branchA = switcher.currentContent();
            assertNotNull(branchA);
            assertEquals("A:dataA", branchA.testTag());
            assertFalse(controller.isPending().peek());
            assertTrue(controller.hasContent().peek());
            MountId mountIdA = branchA.mountId();

            // Start switching to B (blocks until completed).
            selector.set("B");
            ui.commitFrame(4_000_000L);
            assertTrue(controller.isPending().peek());
            assertSame(branchA, switcher.currentContent(), "Previous branch must remain mounted while loading B");
            assertEquals(mountIdA, branchA.mountId());

            // Branch A stays interactive while B is in flight.
            var snapshot = ui.lastHitTestSnapshot();
            assertNotNull(snapshot);
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    10f, 10f, 5_000_000L, snapshot.surfaceGeneration(), snapshot.commitVersion()), ui.visualPose());
            assertEquals(1, clickCount.get());

            pendingByKey.computeIfAbsent("B", _ -> new CompletableFuture<>()).complete("dataB");
            awaitUntil(() -> !uiQueue.isEmpty());
            drainQueue(uiQueue, ui, 6_000_000L);

            assertEquals("B:dataB", switcher.currentContent().testTag());
            assertFalse(controller.isPending().peek());
        }
    }

    /// Rapid switching A -> B -> C cancels B and ignores stale completion; A -> B -> A short-circuits cleanly.
    @Test
    void cancelsSupersededLoadsAndShortCircuitsSwitchBack() {
        var selector = Signal.of("A");
        var controller = new TransitionSwitchController();
        var uiQueue = new ArrayDeque<Runnable>();
        var pendingByKey = new ConcurrentHashMap<String, CompletableFuture<String>>();
        var tokens = new ConcurrentHashMap<String, CancellationToken>();

        var dispatchers = new TaskDispatchers(
                runnable -> Thread.ofVirtual().start(runnable),
                uiQueue::addLast,
                ProgressDeliveryPolicy.COALESCED_IMMEDIATE
        );

        @SuppressWarnings("unchecked")
        var switcher = (TransitionSwitchWidget<String, String>) TransitionSwitch.of(
                        selector,
                        (key, cx) -> {
                            var future = pendingByKey.computeIfAbsent(key, _ -> new CompletableFuture<>());
                            tokens.put(key, cx.cancellation());
                            return future.join();
                        },
                        (key, data) -> Box.create().fixedSize(100f, 40f).testTag(key + ":" + data))
                .controller(controller)
                .materialize();

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(switcher, Environment.empty().with(TaskDispatchers.KEY, dispatchers));
            ui.commitFrame(1_000_000L);
            awaitUntil(() -> tokens.containsKey("A"));
            pendingByKey.get("A").complete("1");
            awaitUntil(() -> !uiQueue.isEmpty());
            drainQueue(uiQueue, ui, 2_000_000L);
            Widget branchA = switcher.currentContent();
            MountId mountIdA = branchA.mountId();
            assertEquals("A:1", branchA.testTag());

            // A -> B -> C cancels B.
            selector.set("B");
            ui.commitFrame(3_000_000L);
            awaitUntil(() -> tokens.containsKey("B"));
            selector.set("C");
            ui.commitFrame(4_000_000L);
            awaitUntil(() -> tokens.containsKey("C"));
            assertTrue(tokens.get("B").isCancelled(), "Superseded load B must be cancelled");

            // Complete B late: must be ignored while C loads.
            pendingByKey.get("B").complete("lateB");
            drainQueue(uiQueue, ui, 5_000_000L);
            assertSame(branchA, switcher.currentContent());

            pendingByKey.get("C").complete("3");
            awaitUntil(() -> !uiQueue.isEmpty());
            drainQueue(uiQueue, ui, 6_000_000L);
            assertEquals("C:3", switcher.currentContent().testTag());

            // Switch back C -> B -> C cancels B and preserves C's MountId.
            Widget branchC = switcher.currentContent();
            MountId mountIdC = branchC.mountId();
            tokens.remove("B");
            pendingByKey.put("B", new CompletableFuture<>());
            selector.set("B");
            ui.commitFrame(7_000_000L);
            awaitUntil(() -> tokens.containsKey("B"));
            assertTrue(controller.isPending().peek());

            selector.set("C");
            ui.commitFrame(8_000_000L);
            assertTrue(tokens.get("B").isCancelled(), "Switching back to committed C must cancel B");
            assertFalse(controller.isPending().peek());
            assertSame(branchC, switcher.currentContent());
            assertEquals(mountIdC, branchC.mountId());
            assertNotEquals(mountIdA, mountIdC);
        }
    }

    /// Failure retains previous interactive branch by default and swaps to fallback when onError returns a spec.
    @Test
    void failureRetainsPreviousOrUsesCustomFallback() {
        var selector = Signal.of("A");
        var controller = new TransitionSwitchController();
        var uiQueue = new ArrayDeque<Runnable>();
        var dispatchers = new TaskDispatchers(
                runnable -> Thread.ofVirtual().start(runnable),
                uiQueue::addLast,
                ProgressDeliveryPolicy.COALESCED_IMMEDIATE
        );

        @SuppressWarnings("unchecked")
        var retainSwitcher = (TransitionSwitchWidget<String, String>) TransitionSwitch.of(
                        selector,
                        (key, _) -> {
                            if ("B".equals(key)) throw new IllegalStateException("load failed");
                            return "ok-" + key;
                        },
                        (key, data) -> Box.create().fixedSize(100f, 40f).testTag(key + ":" + data))
                .controller(controller)
                .materialize();

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(retainSwitcher, Environment.empty().with(TaskDispatchers.KEY, dispatchers));
            ui.commitFrame(1_000_000L);
            awaitUntil(() -> !uiQueue.isEmpty());
            drainQueue(uiQueue, ui, 2_000_000L);
            Widget branchA = retainSwitcher.currentContent();
            assertEquals("A:ok-A", branchA.testTag());

            selector.set("B");
            ui.commitFrame(3_000_000L);
            awaitUntil(() -> !uiQueue.isEmpty());
            drainQueue(uiQueue, ui, 4_000_000L);

            assertSame(branchA, retainSwitcher.currentContent(), "Default onError must keep previous branch");
            assertFalse(controller.isPending().peek());
            assertNotNull(controller.lastError().peek());
            assertEquals("load failed", controller.lastError().peek().getMessage());
        }

        // Custom error fallback swaps cleanly.
        var selector2 = Signal.of("A");
        var controller2 = new TransitionSwitchController();
        var uiQueue2 = new ArrayDeque<Runnable>();
        var dispatchers2 = new TaskDispatchers(
                runnable -> Thread.ofVirtual().start(runnable),
                uiQueue2::addLast,
                ProgressDeliveryPolicy.COALESCED_IMMEDIATE
        );
        @SuppressWarnings("unchecked")
        var fallbackSwitcher = (TransitionSwitchWidget<String, String>) TransitionSwitch.of(
                        selector2,
                        (key, _) -> {
                            if ("B".equals(key)) throw new IllegalStateException("boom");
                            return "ok";
                        },
                        (key, data) -> Box.create().fixedSize(100f, 40f).testTag(key + ":" + data))
                .controller(controller2)
                .onError((key, err) -> Box.create().fixedSize(100f, 40f).testTag("err:" + key))
                .materialize();

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(fallbackSwitcher, Environment.empty().with(TaskDispatchers.KEY, dispatchers2));
            ui.commitFrame(1_000_000L);
            awaitUntil(() -> !uiQueue2.isEmpty());
            drainQueue(uiQueue2, ui, 2_000_000L);
            assertEquals("A:ok", fallbackSwitcher.currentContent().testTag());

            selector2.set("B");
            ui.commitFrame(3_000_000L);
            awaitUntil(() -> !uiQueue2.isEmpty());
            drainQueue(uiQueue2, ui, 4_000_000L);
            assertEquals("err:B", fallbackSwitcher.currentContent().testTag());
            assertFalse(controller2.isPending().peek());
            assertNotNull(controller2.lastError().peek());
        }
    }

    /// Deferred Switch updates urgent indicators in Frame 1 and reconciles heavy branch in Frame 2.
    @Test
    void deferredSwitchReconcilesOnNextFrame() {
        var selector = Signal.of("A");
        var urgentSeen = new ArrayList<String>();
        var built = new ArrayList<String>();
        var staleSeen = new ArrayList<Boolean>();

        var root = new ContainerWidget() {
            @Override
            protected void onMount() {
                mountScope().effect(() -> urgentSeen.add(selector.get()));
            }
        }.children(SwitchWidget.deferred(selector, key -> {
            built.add(key);
            return Box.create().fixedSize(80f, 40f).testTag(key);
        }).onStale(staleSeen::add));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);
            assertEquals(List.of("A"), urgentSeen);
            assertEquals(List.of("A"), built);

            ui.runEventBatch(() -> selector.set("B"));
            ui.commitFrame(2_000_000L);
            assertEquals(List.of("A", "B"), urgentSeen, "Urgent observer must update in Frame 1");
            assertEquals(List.of("A"), built, "Deferred switch must still show A in Frame 1");
            assertTrue(staleSeen.contains(true));

            ui.commitFrame(3_000_000L);
            assertEquals(List.of("A", "B"), built, "Deferred switch must reconcile B in Frame 2");
            assertFalse(staleSeen.getLast());
            assertFalse(ui.hasPendingWork());
        }
    }

    /// Drains queued UI task callbacks and advances commits until settled.
    private static void drainQueue(ArrayDeque<Runnable> uiQueue, UIRuntime ui, long baseTime) {
        long t = baseTime;
        for (int i = 0; i < 6; i++) {
            while (!uiQueue.isEmpty()) {
                uiQueue.removeFirst().run();
            }
            ui.commitFrame(t++);
        }
        while (!uiQueue.isEmpty()) {
            uiQueue.removeFirst().run();
        }
        ui.commitFrame(t);
    }

    /// Waits briefly for a virtual-thread condition without hanging tests.
    private static void awaitUntil(java.util.function.BooleanSupplier condition) {
        long deadline = System.nanoTime() + 3_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("Timed out waiting for async transition condition");
            }
            Thread.onSpinWait();
        }
    }
}
