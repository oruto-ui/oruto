package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.component.SuspenseWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.RestartableTask;
import org.glavo.oruto.core.task.SuspensePolicy;
import org.glavo.oruto.core.task.SuspenseTracker;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.Suspense;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link Suspense}, {@link SuspenseWidget}, {@link SuspenseTracker}, and {@link SuspensePolicy}.
@NotNullByDefault
final class SuspenseTest {
    /// Creates virtual-thread dispatchers draining UI callbacks into {@code uiQueue}.
    private static TaskDispatchers queueDispatchers(ArrayDeque<Runnable> uiQueue) {
        return new TaskDispatchers(
                runnable -> Thread.ofVirtual().start(runnable),
                uiQueue::addLast,
                ProgressDeliveryPolicy.COALESCED_IMMEDIATE
        );
    }

    /// Drains queued UI task callbacks and commits frames until settled.
    private static void drain(ArrayDeque<Runnable> uiQueue, UIRuntime ui, long baseTime) {
        long t = baseTime;
        for (int i = 0; i < 4; i++) {
            while (!uiQueue.isEmpty()) {
                uiQueue.removeFirst().run();
            }
            ui.commitFrame(t++);
        }
    }

    /// Spins briefly until {@code condition} holds or fails on timeout.
    private static void awaitUntil(java.util.function.BooleanSupplier condition) {
        long deadline = System.nanoTime() + 3_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("Timed out waiting for async suspense condition");
            }
            Thread.onSpinWait();
        }
    }

    /// Frame-1 zero-flash custom fallback: child starts task in build(), hides in ActivityMode.HIDDEN, and pauses tickers.
    @Test
    void frameOneCustomFallbackHibernatesChildAndTickers() {
        var uiQueue = new ArrayDeque<Runnable>();
        var gate = new CompletableFuture<String>();
        var childRef = new AtomicReference<Widget>();
        var fallbackWidget = BoxWidget.create().fixedSize(80f, 30f).testTag("fallback");
        var childTicker = new ContainerWidget() {
            @Override
            protected void onMount() {
                runtime().addTicker(mountScope(), new FrameTicker() {
                    @Override public boolean isActive() { return true; }
                    @Override public void tick(long nowNanos) {}
                });
            }
        };
        var loaderComp = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                cx.runTask(_ -> gate.join(), SuspensePolicy.INITIAL_ONLY);
                var box = BoxWidget.create().fixedSize(120f, 50f).testTag("content");
                childRef.set(box);
                return FlexWidget.create(FlexDirection.BLOCK).children(box, childTicker);
            }
        };
        var suspense = SuspenseWidget.of(loaderComp, () -> fallbackWidget);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(suspense, Environment.empty().with(TaskDispatchers.KEY, queueDispatchers(uiQueue)));
            ui.commitFrame(1_000_000L);

            assertTrue(suspense.isSuspended(), "Frame 1 must immediately display fallback");
            assertEquals(List.of(fallbackWidget), suspense.activeChildren());
            assertFalse(childRef.get().isSubtreeActive(), "Child must be hibernated while suspended");
            assertEquals(0, ui.activeTickers(), "Hidden child tickers must pause while fallback is shown");

            gate.complete("done");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue, ui, 2_000_000L);

            assertFalse(suspense.isSuspended());
            assertTrue(childRef.get().isSubtreeActive());
            assertEquals(1, ui.activeTickers(), "Child ticker must resume after reveal");
            assertFalse(ui.hasPendingWork() && ui.activeTickers() == 0);
        }
    }

    /// Multiple sibling tasks reveal atomically without deadlocking when the child is ActivityMode.HIDDEN.
    @Test
    void multiTaskAtomicRevealWithoutHiddenActivityDeadlock() {
        var uiQueue = new ArrayDeque<Runnable>();
        var gateA = new CompletableFuture<String>();
        var gateB = new CompletableFuture<String>();
        var mountIdRef = new AtomicReference<MountId>();
        var fallback = BoxWidget.create().fixedSize(100f, 40f).testTag("loading");

        var childA = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                cx.runTask(_ -> gateA.join(), SuspensePolicy.INITIAL_ONLY);
                return BoxWidget.create().fixedSize(60f, 30f).testTag("A");
            }
        };
        var childB = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                cx.runTask(_ -> gateB.join(), SuspensePolicy.INITIAL_ONLY);
                return BoxWidget.create().fixedSize(60f, 30f).testTag("B");
            }
        };
        var content = FlexWidget.create(FlexDirection.BLOCK).children(childA, childB);
        var suspense = SuspenseWidget.of(content, () -> fallback);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(suspense, Environment.empty().with(TaskDispatchers.KEY, queueDispatchers(uiQueue)));
            ui.commitFrame(1_000_000L);

            mountIdRef.set(content.mountId());
            assertTrue(suspense.isSuspended());
            assertEquals(2, suspense.tracker().currentPendingCount());

            gateA.complete("A");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue, ui, 2_000_000L);
            assertTrue(suspense.isSuspended(), "Boundary must remain suspended while Task B is still pending");
            assertEquals(1, suspense.tracker().currentPendingCount());
            assertFalse(content.isSubtreeActive());

            gateB.complete("B");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue, ui, 3_000_000L);
            assertFalse(suspense.isSuspended(), "Task B completion must wake unpaused tracker");
            assertEquals(0, suspense.tracker().currentPendingCount());
            assertTrue(content.isSubtreeActive());
            assertEquals(mountIdRef.get(), content.mountId(), "Content MountId must survive suspension");
            assertFalse(ui.hasPendingWork());
        }
    }

    /// Automatic placeholder mode unions PLACEHOLDER without remounting or clearing enclosing PRIVACY.
    @Test
    void placeholderModeUnionsRedactionAndPreservesPrivacy() {
        var uiQueue = new ArrayDeque<Runnable>();
        var gate = new CompletableFuture<String>();
        var leafRef = new AtomicReference<Widget>();

        var comp = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                cx.runTask(_ -> gate.join(), SuspensePolicy.INITIAL_ONLY);
                var leaf = BoxWidget.create().fixedSize(80f, 24f);
                leafRef.set(leaf);
                return leaf;
            }
        };
        var root = EnvironmentProvider.redact(RedactionReasons.PRIVACY, SuspenseWidget.placeholder(comp));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(root, Environment.empty().with(TaskDispatchers.KEY, queueDispatchers(uiQueue)));
            ui.commitFrame(1_000_000L);

            Widget leaf = leafRef.get();
            MountId initialMount = leaf.mountId();
            assertTrue(leaf.environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PLACEHOLDER));
            assertTrue(leaf.environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PRIVACY));

            gate.complete("ok");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue, ui, 2_000_000L);

            assertFalse(leaf.environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PLACEHOLDER));
            assertTrue(leaf.environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PRIVACY));
            assertEquals(initialMount, leaf.mountId());
        }
    }

    /// Verifies NONE never suspends, INITIAL_ONLY suspends only first run, and ALWAYS suspends every run.
    @Test
    void suspensePoliciesControlInitialAndSubsequentRestarts() {
        var uiQueue = new ArrayDeque<Runnable>();
        var gate = new AtomicReference<>(new CompletableFuture<String>());
        var noneTaskRef = new AtomicReference<RestartableTask<String>>();
        var initialTaskRef = new AtomicReference<RestartableTask<String>>();
        var alwaysTaskRef = new AtomicReference<RestartableTask<String>>();

        // NONE never suspends.
        var noneSuspense = SuspenseWidget.of(new Component() {
            @Override protected Widget build(BuildContext cx) {
                var task = cx.<String>restartableTask();
                cx.suspendTask(task, SuspensePolicy.NONE);
                noneTaskRef.set(task);
                return BoxWidget.create().fixedSize(40f, 20f);
            }
        }, () -> BoxWidget.create().fixedSize(40f, 20f));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(noneSuspense, Environment.empty().with(TaskDispatchers.KEY, queueDispatchers(uiQueue)));
            ui.commitFrame(1L);
            var f = new CompletableFuture<String>();
            noneTaskRef.get().restart(_ -> f.join());
            ui.commitFrame(2L);
            assertFalse(noneSuspense.isSuspended());
            f.complete("ok");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue, ui, 3L);
        }

        // INITIAL_ONLY suspends first run only.
        var initialSuspense = SuspenseWidget.of(new Component() {
            @Override protected Widget build(BuildContext cx) {
                var task = cx.<String>restartableTask();
                cx.suspendTask(task, SuspensePolicy.INITIAL_ONLY);
                initialTaskRef.set(task);
                return BoxWidget.create().fixedSize(40f, 20f);
            }
        }, () -> BoxWidget.create().fixedSize(40f, 20f));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(initialSuspense, Environment.empty().with(TaskDispatchers.KEY, queueDispatchers(uiQueue)));
            ui.commitFrame(1L);
            var f1 = new CompletableFuture<String>();
            initialTaskRef.get().restart(_ -> f1.join());
            ui.commitFrame(2L);
            assertTrue(initialSuspense.isSuspended());
            f1.complete("first");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue, ui, 3L);
            assertFalse(initialSuspense.isSuspended());

            var f2 = new CompletableFuture<String>();
            initialTaskRef.get().restart(_ -> f2.join());
            ui.commitFrame(10L);
            assertFalse(initialSuspense.isSuspended(), "INITIAL_ONLY must not re-suspend subsequent restarts");
            f2.complete("second");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue, ui, 11L);
        }

        // ALWAYS suspends every run.
        var alwaysSuspense = SuspenseWidget.of(new Component() {
            @Override protected Widget build(BuildContext cx) {
                var task = cx.<String>restartableTask();
                cx.suspendTask(task, SuspensePolicy.ALWAYS);
                alwaysTaskRef.set(task);
                return BoxWidget.create().fixedSize(40f, 20f);
            }
        }, () -> BoxWidget.create().fixedSize(40f, 20f));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(alwaysSuspense, Environment.empty().with(TaskDispatchers.KEY, queueDispatchers(uiQueue)));
            ui.commitFrame(1L);
            var f1 = new CompletableFuture<String>();
            alwaysTaskRef.get().restart(_ -> f1.join());
            ui.commitFrame(2L);
            assertTrue(alwaysSuspense.isSuspended());
            f1.complete("first");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue, ui, 3L);
            assertFalse(alwaysSuspense.isSuspended());

            var f2 = new CompletableFuture<String>();
            alwaysTaskRef.get().restart(_ -> f2.join());
            ui.commitFrame(10L);
            assertTrue(alwaysSuspense.isSuspended(), "ALWAYS must re-suspend subsequent restarts");
            f2.complete("second");
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue, ui, 11L);
            assertFalse(alwaysSuspense.isSuspended());
        }
        assertNotNull(gate.get());
    }

    /// Anti-flash suppresses fallback for fast resolves, holds slow fallback for minFallbackDuration, and cleans up on unmount.
    @Test
    void antiFlashTimingDelaysHoldsAndCancelsDeadlines() {
        long[] now = {0L};
        var pending = Signal.ofBoolean(true);
        var fallbackBuilds = new AtomicInteger();

        // Fast resolve (< fallbackDelay) never builds fallback.
        var fast = SuspenseWidget.of(new Component() {
            @Override protected Widget build(BuildContext cx) {
                cx.suspendWhile(pending);
                return BoxWidget.create().fixedSize(50f, 20f);
            }
        }, () -> {
            fallbackBuilds.incrementAndGet();
            return BoxWidget.create().fixedSize(50f, 20f);
        }).fallbackDelay(Duration.ofMillis(120)).minFallbackDuration(Duration.ofMillis(250));

        try (var ui = new UIRuntime()) {
            ui.setMonotonicClock(() -> now[0]);
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(fast);
            ui.commitFrame(1L);
            assertEquals(0, fallbackBuilds.get());
            assertTrue(ui.nextDeadlineNanos() < Long.MAX_VALUE);

            now[0] = 50_000_000L;
            pending.set(false);
            ui.commitFrame(2L);
            assertEquals(0, fallbackBuilds.get(), "Fast resolve must never construct fallback");
            assertFalse(fast.isSuspended());
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());
        }

        // Slow resolve shows fallback after delay and holds until minFallbackDuration elapses.
        pending.set(true);
        fallbackBuilds.set(0);
        now[0] = 0L;
        var slow = SuspenseWidget.of(new Component() {
            @Override protected Widget build(BuildContext cx) {
                cx.suspendWhile(pending);
                return BoxWidget.create().fixedSize(50f, 20f);
            }
        }, () -> {
            fallbackBuilds.incrementAndGet();
            return BoxWidget.create().fixedSize(50f, 20f);
        }).fallbackDelay(Duration.ofMillis(100)).minFallbackDuration(Duration.ofMillis(200));

        try (var ui = new UIRuntime()) {
            ui.setMonotonicClock(() -> now[0]);
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(slow);
            ui.commitFrame(1L);
            assertEquals(0, fallbackBuilds.get());

            now[0] = 100_000_000L;
            assertTrue(ui.dispatchDueDeadlines(now[0]));
            ui.commitFrame(2L);
            assertEquals(1, fallbackBuilds.get());
            assertTrue(slow.isSuspended());

            // Resolve 10ms after fallback appeared: must keep holding fallback.
            now[0] = 110_000_000L;
            pending.set(false);
            ui.commitFrame(3L);
            assertTrue(slow.isSuspended(), "Fallback must stay held during minFallbackDuration");

            now[0] = 300_000_000L;
            assertTrue(ui.dispatchDueDeadlines(now[0]));
            ui.commitFrame(4L);
            assertFalse(slow.isSuspended());
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());

            // Unmount during active delay cancels deadline cleanly.
            pending.set(true);
            ui.commitFrame(5L);
            assertTrue(ui.nextDeadlineNanos() < Long.MAX_VALUE);
            ui.unmount();
            ui.commitFrame(6L);
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());
        }
    }

    /// Failed tasks release tokens, and failed builds inside ErrorBoundary release TentativeScope tokens cleanly.
    @Test
    void failedTaskAndBuildRollbackReleasePendingTokens() {
        var uiQueue = new ArrayDeque<Runnable>();
        var failingSuspense = SuspenseWidget.of(new Component() {
            @Override protected Widget build(BuildContext cx) {
                cx.runTask(_ -> { throw new IllegalStateException("task boom"); }, SuspensePolicy.INITIAL_ONLY);
                return BoxWidget.create().fixedSize(40f, 20f);
            }
        }, () -> BoxWidget.create().fixedSize(40f, 20f));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(failingSuspense, Environment.empty().with(TaskDispatchers.KEY, queueDispatchers(uiQueue)));
            ui.commitFrame(1L);
            assertTrue(failingSuspense.isSuspended());
            awaitUntil(() -> !uiQueue.isEmpty());
            drain(uiQueue, ui, 2L);
            assertFalse(failingSuspense.isSuspended(), "Failed task must release pending token");
            assertEquals(0, failingSuspense.tracker().currentPendingCount());
        }

        var tokenRef = new AtomicReference<Subscription>();
        var rollbackSuspense = SuspenseWidget.of(
                new ErrorBoundary(new Component() {
                    @Override protected Widget build(BuildContext cx) {
                        var tracker = Objects.requireNonNull(cx.suspenseTracker());
                        var token = tracker.beginPending();
                        cx.scope().onDispose(token::unsubscribe);
                        tokenRef.set(token);
                        throw new IllegalStateException("build boom");
                    }
                }, err -> BoxWidget.create().fixedSize(40f, 20f).testTag("recovered")),
                () -> Box.create().fixedSize(40f, 20f));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(rollbackSuspense);
            ui.commitFrame(1L);
            assertNotNull(tokenRef.get());
            assertFalse(rollbackSuspense.isSuspended(), "Rolled-back build must release pending token");
            assertEquals(0, rollbackSuspense.tracker().currentPendingCount());
        }
    }

    /// Binding a fallback observer to tracker.pendingCountSignal() updates safely without phase violations.
    @Test
    void trackerReactiveSignalsUpdateSafely() {
        var trackerRef = new AtomicReference<SuspenseTracker>();
        var seenCounts = new ArrayList<Integer>();
        var p1 = Signal.ofBoolean(true);
        var p2 = Signal.ofBoolean(true);

        var suspense = SuspenseWidget.of(new Component() {
            @Override protected Widget build(BuildContext cx) {
                trackerRef.set(cx.suspenseTracker());
                cx.suspendWhile(p1);
                cx.suspendWhile(p2);
                return BoxWidget.create().fixedSize(60f, 20f);
            }
        }, () -> new ContainerWidget() {
            @Override protected void onMount() {
                var t = trackerRef.get();
                assertNotNull(t);
                mountScope().effect(() -> seenCounts.add(t.pendingCountSignal().get()));
            }
        });

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 60f), 1f, Color.WHITE);
            ui.mount(suspense);
            ui.commitFrame(1L);
            assertEquals(List.of(2), seenCounts);

            p1.set(false);
            ui.commitFrame(2L);
            // Mirror signal updates post-commit on Frame 2 and notifies the fallback observer on Frame 3.
            ui.commitFrame(3L);
            assertEquals(List.of(2, 1), seenCounts);

            p2.set(false);
            ui.commitFrame(4L);
            assertFalse(suspense.isSuspended());
        }
    }
}
