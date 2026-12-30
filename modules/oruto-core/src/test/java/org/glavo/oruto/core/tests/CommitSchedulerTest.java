package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.CommitPhaseViolationException;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.component.KeyedEachWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.VirtualizationScope;
import org.glavo.oruto.core.component.Widget;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.core.CommitPhase.*;
import static org.junit.jupiter.api.Assertions.*;

/// The same phase barriers apply to host hooks, reactive jobs and user builds.
@NotNullByDefault
final class CommitSchedulerTest {
    /// A callback that constructs a node under the real phase-three guard.
    @NotNullByDefault
    private static final class Factory extends Component {
        /// User code supplied by each test.
        private final Function<BuildContext, Widget> create;

        /// Creates an isolated owner.
        Factory(Function<BuildContext, Widget> create) {
            this.create = create;
        }

        /// Executes once per attempt.
        @Override
        protected Widget build(BuildContext cx) {
            return create.apply(cx);
        }
    }

    /// A frame samples each hook once and idle frames do nothing.
    @Test
    void orderAndIdle() {
        try (var ui = new UIRuntime()) {
            var seen = new ArrayList<CommitPhase>();
            assertFalse(ui.hasPendingWork());
            assertNull(ui.commitFrame(0));
            for (var phase : CommitPhase.values()) {
                if (phase != IDLE) ui.setPhaseHook(phase, () -> seen.add(ui.currentPhase()));
            }
            ui.runEventBatch(() -> ui.mount(new ContainerWidget()));
            var result = Objects.requireNonNull(ui.commitFrame(20));
            assertEquals(List.of(EVENT_BATCH, REACTIVE_PROPAGATION, STRUCTURAL_RECONCILIATION,
                    STYLE_RESOLUTION, LAYOUT_AND_SNAP, SCENE_PROJECTION, ATOMIC_PUBLISH, POST_COMMIT_EFFECTS), seen);
            assertEquals(20, result.frameTimeNanos());
            assertEquals(1, result.commitVersion());
            assertFalse(ui.hasPendingWork());
            assertNull(ui.commitFrame(21));
            ui.replaceSurface();
            var next = Objects.requireNonNull(ui.commitFrame(22));
            assertEquals(result.surfaceGeneration() + 1, next.surfaceGeneration());
            assertEquals(2, next.commitVersion());
        }
    }

    /// Neither no-op writes nor indirect setters may bypass the barriers.
    @Test
    void phaseWritesAndReentry() {
        try (var ui = new UIRuntime()) {
            var n = Signal.ofInt(42);
            var node = new ContainerWidget();
            ui.mount(node);
            ui.commitFrame(0);
            for (var stage : List.of(REACTIVE_PROPAGATION, STRUCTURAL_RECONCILIATION,
                    STYLE_RESOLUTION, LAYOUT_AND_SNAP, SCENE_PROJECTION, ATOMIC_PUBLISH)) {
                ui.setPhaseHook(stage, () -> {
                    var ex = assertThrows(CommitPhaseViolationException.class, () -> n.set(42));
                    assertEquals(stage, ex.phase());
                    assertThrows(CommitPhaseViolationException.class, n::inc);
                    assertThrows(CommitPhaseViolationException.class, () -> Signal.ofInt(0).inc());
                    assertThrows(CommitPhaseViolationException.class, () -> node.children(new ContainerWidget()));
                    assertThrows(CommitPhaseViolationException.class, () -> node.markDirty(DirtyDomain.PAINT));
                    assertThrows(CommitPhaseViolationException.class, () -> ui.commitFrame(1));
                });
            }
            ui.runEventBatch(n::inc);
            ui.scheduleAfterCommit(() -> {
                assertEquals(POST_COMMIT_EFFECTS, ui.currentPhase());
                n.inc();
            });
            ui.commitFrame(1);
            assertEquals(44, n.peek());
            assertEquals(IDLE, ui.currentPhase());
            assertFalse(ui.hasPendingWork());
        }
    }

    /// A build may initialize its own sources but not those allocated by a neighboring build.
    @Test
    void isolatedLocalCutoffs() {
        var outside = Signal.ofInt(1);
        var local = new AtomicReference<IntSignal>();
        try (var ui = new UIRuntime()) {
            var first = new Factory(cx -> {
                assertEquals(STRUCTURAL_RECONCILIATION, ui.currentPhase());
                var count = cx.intState("count", 0);
                count.set(7);
                local.set(count);
                return new ContainerWidget();
            });
            var second = new Factory(cx -> {
                assertThrows(CommitPhaseViolationException.class, () -> local.get().inc());
                assertThrows(CommitPhaseViolationException.class, outside::inc);
                return new ContainerWidget();
            });
            ui.mount(new ContainerWidget().children(first, second));
            ui.commitFrame(0);
            assertEquals(7, local.get().peek());
            var bad = new Factory(cx -> {
                outside.inc();
                return new ContainerWidget();
            });
            ui.mount(bad);
            assertEquals(STRUCTURAL_RECONCILIATION,
                    assertThrows(CommitPhaseViolationException.class, () -> ui.commitFrame(1)).phase());
            assertEquals(1, outside.get());
            assertFalse(bad.isMounted());
            assertTrue(first.isMounted());
            assertEquals(1, ui.commitVersion());
        }
    }

    /// Lazy branch and fallback builders may initialize fresh local signals but never pre-existing ones.
    @Test
    void lazyBuilderLocalCutoffs() {
        var outside = Signal.ofInt(1);
        var switchKey = Signal.of(1);
        var switchLocal = new AtomicReference<IntSignal>();
        var showFlag = Signal.ofBoolean(false);
        var keyedItems = Signal.of(List.of(1));
        var keyedLocal = new AtomicReference<IntSignal>();
        var faultArmed = Signal.ofBoolean(false);
        try (var ui = new UIRuntime()) {
            var sw = SwitchWidget.of(switchKey, key -> {
                var own = Signal.ofInt(0);
                own.set(key * 10);
                if (key == 1) {
                    switchLocal.set(own);
                } else {
                    assertEquals(STRUCTURAL_RECONCILIATION,
                            assertThrows(CommitPhaseViolationException.class, () -> switchLocal.get().inc()).phase());
                }
                assertEquals(STRUCTURAL_RECONCILIATION,
                        assertThrows(CommitPhaseViolationException.class, outside::inc).phase());
                return new ContainerWidget();
            });
            var show = ShowWidget.when(showFlag, () -> {
                var own = Signal.ofInt(0);
                own.set(5);
                assertEquals(STRUCTURAL_RECONCILIATION,
                        assertThrows(CommitPhaseViolationException.class, () -> switchLocal.get().inc()).phase());
                assertEquals(STRUCTURAL_RECONCILIATION,
                        assertThrows(CommitPhaseViolationException.class, outside::inc).phase());
                return new ContainerWidget();
            });
            var each = KeyedEachWidget.of(keyedItems, k -> k, (item, index) -> {
                var own = Signal.ofInt(0);
                own.set(item.peek() * 20);
                if (item.peek() == 1) {
                    keyedLocal.set(own);
                } else {
                    assertEquals(STRUCTURAL_RECONCILIATION,
                            assertThrows(CommitPhaseViolationException.class, () -> keyedLocal.get().inc()).phase());
                }
                assertEquals(STRUCTURAL_RECONCILIATION,
                        assertThrows(CommitPhaseViolationException.class, () -> ((Signal<Integer>) item).set(99)).phase());
                assertEquals(STRUCTURAL_RECONCILIATION,
                        assertThrows(CommitPhaseViolationException.class, () -> ((IntSignal) index).set(99)).phase());
                assertEquals(STRUCTURAL_RECONCILIATION,
                        assertThrows(CommitPhaseViolationException.class, outside::inc).phase());
                return new ContainerWidget();
            });
            var fault = new Factory(cx -> {
                cx.scope().effect(() -> {
                    if (faultArmed.get()) throw new IllegalStateException("Boom");
                });
                return new ContainerWidget();
            });
            var boundary = new ErrorBoundary(fault, ex -> {
                var own = Signal.ofInt(0);
                own.set(30);
                assertEquals(STRUCTURAL_RECONCILIATION,
                        assertThrows(CommitPhaseViolationException.class, () -> switchLocal.get().inc()).phase());
                assertEquals(STRUCTURAL_RECONCILIATION,
                        assertThrows(CommitPhaseViolationException.class, outside::inc).phase());
                return new ContainerWidget();
            });
            ui.mount(new ContainerWidget().children(sw, show, each, boundary));
            ui.commitFrame(0);
            assertEquals(10, switchLocal.get().peek());
            assertEquals(20, keyedLocal.get().peek());
            ui.runEventBatch(() -> {
                switchKey.set(2);
                showFlag.set(true);
                keyedItems.set(List.of(1, 2));
                faultArmed.set(true);
            });
            ui.commitFrame(1);
            assertEquals(1, outside.peek());
            assertEquals(10, switchLocal.get().peek());
            assertEquals(20, keyedLocal.get().peek());
        }
    }

    /// A new local source may change after its binding subscribed in the same build.
    @Test
    void settlesLocalInitialization() {
        try (var ui = new UIRuntime()) {
            var seen = new ArrayList<Integer>();
            ui.mount(new Factory(cx -> {
                var count = cx.intState("count", 0);
                cx.scope().effect(() -> seen.add(count.get()));
                count.set(2);
                return new ContainerWidget();
            }));
            ui.commitFrame(0);
            assertEquals(List.of(0, 2), seen);
            assertFalse(ui.hasPendingWork());
        }
    }

    /// Jobs from a mounted effect are deferred until propagation and released on detach.
    @Test
    void effectPhase() {
        var n = Signal.ofInt(0);
        var seen = new ArrayList<Integer>();
        try (var ui = new UIRuntime()) {
            ui.mount(new Factory(cx -> {
                cx.scope().effect(() -> {
                    if (n.get() > 0) {
                        assertEquals(REACTIVE_PROPAGATION, ui.currentPhase());
                        assertThrows(CommitPhaseViolationException.class, n::inc);
                    }
                    seen.add(n.get());
                });
                return new ContainerWidget();
            }));
            ui.commitFrame(1);
            ui.runEventBatch(() -> {
                n.inc();
                n.inc();
            });
            assertEquals(List.of(0), seen);
            ui.commitFrame(2);
            assertEquals(List.of(0, 2), seen);
            ui.unmount();
            ui.commitFrame(3);
            n.inc();
            assertFalse(ui.hasPendingWork());
        }
    }

    /// A virtualization grant cannot affect an already visited sibling or survive the callback.
    @Test
    void viewportOnly() {
        try (var ui = new UIRuntime()) {
            var sibling = new ContainerWidget();
            var viewport = new ContainerWidget();
            var root = new ContainerWidget().children(sibling, viewport);
            var slot = new ContainerWidget();
            var saved = new AtomicReference<VirtualizationScope>();
            var visited = new ArrayList<Widget>();
            ui.setLayoutHook((node, time) -> {
                visited.add(node);
                if (node == viewport) {
                    assertThrows(CommitPhaseViolationException.class,
                            () -> ui.withVirtualization(sibling, s -> s.slots(slot)));
                    ui.withVirtualization(viewport, scope -> {
                        saved.set(scope);
                        assertThrows(CommitPhaseViolationException.class, () -> root.markDirty(DirtyDomain.LAYOUT));
                        assertThrows(CommitPhaseViolationException.class, () -> sibling.children(slot));
                        scope.slots(slot);
                    });
                }
            });
            ui.mount(root);
            ui.commitFrame(0);
            assertEquals(List.of(root, sibling, viewport, slot), visited);
            assertTrue(slot.isMounted());
            assertThrows(IllegalStateException.class, () -> saved.get().slots());
            assertFalse(ui.hasPendingWork());
        }
    }

    /// Retirement runs after atomic publication. Cleanup writes belong to the next batch.
    @Test
    void teardownSeesPublishedVersion() {
        try (var ui = new UIRuntime()) {
            var version = Signal.ofLong(0);
            ui.mount(new Factory(cx -> {
                cx.scope().onDispose(() -> {
                    assertEquals(POST_COMMIT_EFFECTS, ui.currentPhase());
                    version.set(ui.commitVersion());
                });
                return new ContainerWidget();
            }));
            ui.commitFrame(0);
            ui.unmount();
            ui.commitFrame(1);
            assertEquals(2, version.peek());
            assertFalse(ui.hasPendingWork());
        }
    }

    /// Each recursively scheduled callback requires a distinct bounded publication.
    @Test
    void cascadeLimit() {
        try (var ui = new UIRuntime()) {
            var repeat = new AtomicReference<Runnable>();
            repeat.set(() -> ui.scheduleAfterCommit(repeat.get()));
            ui.scheduleAfterCommit(repeat.get());
            assertThrows(IllegalStateException.class, () -> ui.commitFrame(0));
            assertEquals(32, ui.commitVersion());
            assertEquals(IDLE, ui.currentPhase());
            assertFalse(ui.hasPendingWork());
        }
    }

    /// The host rejects a second writer before touching state.
    @Test
    void foreignThread() throws Exception {
        try (var ui = new UIRuntime()) {
            var task = new FutureTask<>(() -> ui.commitFrame(0));
            Thread.startVirtualThread(task);
            assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class, task::get).getCause());
            assertEquals(0, ui.commitVersion());
        }
    }
}
