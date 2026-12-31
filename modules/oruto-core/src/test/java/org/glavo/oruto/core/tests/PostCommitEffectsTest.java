package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.base.reactive.WatchOptions;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.FlushTiming;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.layout.LayoutGeometry;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link FlushTiming}, {@code postEffect}, {@code postWatch}, and {@code watch} on {@link BuildContext} and {@link Widget}.
@NotNullByDefault
final class PostCommitEffectsTest {
    /// Verifies postEffect defers initial run to Phase 8 after layout rather than running inside build().
    @Test
    void initialPostEffectRunsInPhase8AfterLayout() {
        var events = new ArrayList<String>();
        var measuredSize = new AtomicReference<@Nullable Size>();
        var box = BoxWidget.create().fixedSize(120f, 48f);
        var component = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                events.add("build:" + cx.runtime().currentPhase());
                cx.postEffect(() -> {
                    events.add("post:" + cx.runtime().currentPhase());
                    @Nullable LayoutGeometry geo = box.layoutGeometry();
                    if (geo != null) {
                        measuredSize.set(new Size(geo.logicalBounds().width(), geo.logicalBounds().height()));
                    }
                });
                return FlexWidget.create(FlexDirection.BLOCK)
                        .crossAxisAlignment(CrossAxisAlignment.START)
                        .children(box);
            }
        };

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 240f), 1f, Color.WHITE);
            ui.mount(component);
            assertTrue(events.isEmpty());

            ui.commitFrame(1_000_000L);
            assertEquals(List.of(
                    "build:" + CommitPhase.STRUCTURAL_RECONCILIATION,
                    "post:" + CommitPhase.POST_COMMIT_EFFECTS), events);
            assertEquals(new Size(120f, 48f), measuredSize.get());
        }
    }

    /// Verifies external signal writes and focus requests succeed cleanly inside postEffect and postWatch.
    @Test
    void signalAndFocusMutationsAreSafeInsidePostEffectAndPostWatch() {
        var trigger = Signal.ofInt(0);
        var mirror = Signal.ofInt(-1);
        var effectCount = new AtomicInteger();
        var watchEvents = new ArrayList<String>();
        var focusable = BoxWidget.create().fixedSize(64f, 32f).focusable(true);
        var component = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                cx.postEffect(() -> {
                    effectCount.incrementAndGet();
                    mirror.set(10);
                    cx.runtime().focusManager().requestFocus(new FocusTarget(focusable), FocusOrigin.PROGRAMMATIC);
                });
                cx.postWatch(trigger::get, (prev, next) -> {
                    assertEquals(CommitPhase.POST_COMMIT_EFFECTS, cx.runtime().currentPhase());
                    watchEvents.add(prev + "->" + next);
                    mirror.set(next * 100);
                });
                return focusable;
            }
        };

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(component);
            ui.commitFrame(1_000_000L);
            assertEquals(1, effectCount.get());
            assertEquals(10, mirror.peek());
            assertNotNull(ui.focusManager().currentFocus());
            assertEquals(focusable, ui.focusManager().currentFocus().widget());
            assertEquals(List.of(), watchEvents);

            trigger.set(2);
            ui.commitFrame(16_000_000L);
            assertEquals(List.of("0->2"), watchEvents);
            assertEquals(200, mirror.peek());
        }
    }

    /// Verifies multiple writes inside one event batch coalesce into a single Phase 8 postWatch call.
    @Test
    void batchWritesCoalesceIntoSinglePostWatchCall() {
        var source = Signal.ofInt(0);
        var events = new ArrayList<String>();
        var component = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                cx.postWatch(source::get, (prev, next) -> {
                    assertEquals(CommitPhase.POST_COMMIT_EFFECTS, cx.runtime().currentPhase());
                    events.add(prev + "->" + next);
                });
                return BoxWidget.create().fixedSize(40f, 20f);
            }
        };

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(component);
            ui.commitFrame(1_000_000L);
            assertEquals(List.of(), events);

            ui.runEventBatch(() -> {
                source.set(1);
                source.set(2);
                source.set(3);
            });
            ui.commitFrame(16_000_000L);
            assertEquals(List.of("0->3"), events);
        }
    }

    /// Verifies unsubscribing before Phase 8, build() rollback, and unmount cancel postEffect and run cleanup cleanly.
    @Test
    void unsubscribeRollbackAndUnmountCancelPostEffects() {
        var unsubRuns = new AtomicInteger();
        var unmountLog = new ArrayList<String>();
        var source = Signal.ofInt(0);
        var unsubComponent = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                Subscription sub = cx.postEffect(run -> {
                    unsubRuns.incrementAndGet();
                    run.onDispose(() -> unmountLog.add("unsub-cleanup"));
                });
                sub.unsubscribe();
                cx.postWatch(source::get, (prev, next, run) -> {
                    unmountLog.add("watch:" + prev + "->" + next);
                    run.onDispose(() -> unmountLog.add("watch-cleanup:" + next));
                }, WatchOptions.IMMEDIATE);
                return BoxWidget.create().fixedSize(20f, 20f);
            }
        };

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(unsubComponent);
            ui.commitFrame(1_000_000L);
            assertEquals(0, unsubRuns.get(), "Unsubscribed postEffect must never run");
            assertEquals(List.of("watch:null->0"), unmountLog);

            ui.unmount();
            ui.commitFrame(16_000_000L);
            assertEquals(List.of("watch:null->0", "watch-cleanup:0"), unmountLog);
        }

        // Failed build() after registering postEffect must never execute in Phase 8.
        var rollbackRuns = new AtomicInteger();
        var failing = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                cx.postEffect(rollbackRuns::incrementAndGet);
                throw new IllegalStateException("build rollback");
            }
        };
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(failing);
            assertThrows(IllegalStateException.class, () -> ui.commitFrame(1_000_000L));
            assertEquals(0, rollbackRuns.get());
        }
    }

    /// Verifies postEffect and postWatch hibernate cleanly under ActivityMode.HIDDEN with zero pending work.
    @Test
    void hibernatesUnderHiddenActivityAndReplaysOnceOnVisible() {
        var mode = Signal.of(ActivityMode.HIDDEN);
        var watched = Signal.ofInt(10);
        var effectRuns = new AtomicInteger();
        var watchEvents = new ArrayList<String>();
        var widgetEffectRuns = new AtomicInteger();

        var child = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                cx.postEffect(() -> {
                    assertEquals(CommitPhase.POST_COMMIT_EFFECTS, cx.runtime().currentPhase());
                    effectRuns.incrementAndGet();
                });
                cx.postWatch(watched::get, (prev, next) -> {
                    assertEquals(CommitPhase.POST_COMMIT_EFFECTS, cx.runtime().currentPhase());
                    watchEvents.add(prev + "->" + next);
                });
                return new ContainerWidget() {
                    @Override
                    protected void onMount() {
                        postEffect(widgetEffectRuns::incrementAndGet);
                    }
                };
            }
        };

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(ActivityWidget.of(mode, child));
            ui.commitFrame(1_000_000L);
            assertEquals(0, effectRuns.get());
            assertEquals(0, widgetEffectRuns.get());
            assertEquals(List.of(), watchEvents);
            assertFalse(ui.hasPendingWork());

            // Becoming VISIBLE runs initial postEffects and captures baseline for lazy postWatch.
            mode.set(ActivityMode.VISIBLE);
            ui.commitFrame(16_000_000L);
            assertEquals(1, effectRuns.get());
            assertEquals(1, widgetEffectRuns.get());
            assertEquals(List.of(), watchEvents);

            // Returning to HIDDEN suppresses watch deliveries while paused and coalesces writes.
            mode.set(ActivityMode.HIDDEN);
            ui.commitFrame(32_000_000L);
            watched.set(11);
            watched.set(12);
            watched.set(13);
            ui.commitFrame(48_000_000L);
            assertEquals(List.of(), watchEvents);
            assertFalse(ui.hasPendingWork());

            mode.set(ActivityMode.VISIBLE);
            ui.commitFrame(64_000_000L);
            assertEquals(List.of("10->13"), watchEvents);
        }
    }

    /// Verifies FlushTiming.REACTIVE runs in Phase 2 while FlushTiming.POST_COMMIT runs in Phase 8.
    @Test
    void flushTimingDistinguishesReactiveAndPostCommitPhases() {
        var source = Signal.ofInt(0);
        var reactivePhases = new ArrayList<CommitPhase>();
        var postPhases = new ArrayList<CommitPhase>();
        var watchReactivePhases = new ArrayList<CommitPhase>();
        var watchPostPhases = new ArrayList<CommitPhase>();
        var component = new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                cx.effect(FlushTiming.REACTIVE, () -> {
                    source.get();
                    reactivePhases.add(cx.runtime().currentPhase());
                });
                cx.effect(FlushTiming.POST_COMMIT, () -> {
                    source.get();
                    postPhases.add(cx.runtime().currentPhase());
                });
                cx.watch(FlushTiming.REACTIVE, source::get, (p, n) -> watchReactivePhases.add(cx.runtime().currentPhase()));
                cx.watch(FlushTiming.POST_COMMIT, source::get, (p, n) -> watchPostPhases.add(cx.runtime().currentPhase()));
                return BoxWidget.create().fixedSize(24f, 24f);
            }
        };

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(component);
            ui.commitFrame(1_000_000L);
            assertEquals(List.of(CommitPhase.STRUCTURAL_RECONCILIATION), reactivePhases);
            assertEquals(List.of(CommitPhase.POST_COMMIT_EFFECTS), postPhases);
            assertEquals(List.of(), watchReactivePhases);
            assertEquals(List.of(), watchPostPhases);

            source.set(1);
            ui.commitFrame(16_000_000L);
            assertEquals(List.of(CommitPhase.STRUCTURAL_RECONCILIATION, CommitPhase.REACTIVE_PROPAGATION), reactivePhases);
            assertEquals(List.of(CommitPhase.POST_COMMIT_EFFECTS, CommitPhase.POST_COMMIT_EFFECTS), postPhases);
            assertEquals(List.of(CommitPhase.REACTIVE_PROPAGATION), watchReactivePhases);
            assertEquals(List.of(CommitPhase.POST_COMMIT_EFFECTS), watchPostPhases);
        }
    }
}
