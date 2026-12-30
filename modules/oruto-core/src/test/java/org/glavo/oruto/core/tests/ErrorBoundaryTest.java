package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.core.CommitPhase.*;
import static org.junit.jupiter.api.Assertions.*;

/// Faults are injected through public APIs on real mounted branches.
@NotNullByDefault
final class ErrorBoundaryTest {
    /// A component capable of failing at build time or during propagation.
    @NotNullByDefault
    private static final class Fault extends Component {
        /// Trigger shared by callbacks and the test.
        private final BooleanSignal armed = Signal.ofBoolean(false);
        /// Phase in which to throw.
        private final CommitPhase phase;
        /// Observer history detects leaks after a failed mount.
        private final List<Boolean> seen = new ArrayList<>();
        /// Only a committed mount may dispatch this hook.
        private boolean published;
        /// Lifetime evidence retained after rollback.
        private final List<BuildContext> contexts = new ArrayList<>();

        /// Configures the throw site.
        Fault(CommitPhase phase) {
            this.phase = phase;
        }

        /// Raises a diagnostic only at the requested point.
        void failAt(CommitPhase stage) {
            if (phase == stage && armed.get()) throw new IllegalArgumentException("Injected " + phase);
        }

        /// Installs a real effect, selector and dynamic style.
        @Override
        protected Widget build(BuildContext cx) {
            contexts.add(cx);
            cx.intState("provisional", 1);
            cx.runtime().scheduleAfterCommit(() -> published = true);
            cx.scope().effect(() -> {
                seen.add(armed.get());
                failAt(REACTIVE_PROPAGATION);
            });
            failAt(STRUCTURAL_RECONCILIATION);
            var branch = ShowWidget.when(armed, () -> {
                failAt(STRUCTURAL_RECONCILIATION);
                return new ContainerWidget();
            });
            return branch.style(s -> s.opacity(() -> {
                failAt(STYLE_RESOLUTION);
                return 1f;
            }));
        }
    }

    /// A failed build cannot leak subscriptions or publish partial children.
    @Test
    void tentativeRollback() {
        try (var ui = new UIRuntime()) {
            var broken = new Fault(STRUCTURAL_RECONCILIATION);
            broken.armed.set(true);
            var fallback = new ContainerWidget();
            var boundary = new ErrorBoundary(broken, ex -> fallback);
            ui.mount(boundary);
            ui.commitFrame(1);
            assertSame(fallback, boundary.children().getFirst());
            assertTrue(fallback.isMounted());
            assertFalse(broken.published);
            assertEquals(2, broken.stateOwner().intState("provisional", 2).peek());
            assertTrue(broken.contexts.getFirst().scope().isDisposed());
            assertFalse(broken.contexts.getFirst().mountGuard().isAlive());
            broken.armed.set(false);
            assertFalse(ui.hasPendingWork());
            assertEquals(List.of(true), broken.seen);
        }
    }

    /// The nearest boundary alone recovers. Later siblings retain their pending domains.
    @Test
    void recoversEveryMountedPhase() {
        for (var stage : List.of(REACTIVE_PROPAGATION, STRUCTURAL_RECONCILIATION, STYLE_RESOLUTION,
                LAYOUT_AND_SNAP, SCENE_PROJECTION)) {
            try (var ui = new UIRuntime()) {
                var fault = new Fault(stage);
                var healthy = new ContainerWidget();
                var fallback = new ContainerWidget();
                var failures = new ArrayList<Throwable>();
                var released = new ArrayList<Widget>();
                var projected = new ArrayList<Widget>();
                var boundary = new ErrorBoundary(fault, ex -> {
                    assertFalse(fault.isMounted());
                    failures.add(ex);
                    return fallback;
                });
                var outer = new ErrorBoundary(new ContainerWidget().children(boundary, healthy),
                        ex -> fail("Wrong boundary", ex));
                ui.setUnmountHook(released::add);
                ui.setLayoutHook((node, time) -> {
                    if (node == fault) fault.failAt(LAYOUT_AND_SNAP);
                });
                ui.setProjectionHook((node, time) -> {
                    if (node == fault) fault.failAt(SCENE_PROJECTION);
                    if (time == 2 && node == healthy) assertTrue((node.dirtyMask() & DirtyDomain.SEMANTICS.mask()) != 0);
                    projected.add(node);
                });
                ui.mount(outer);
                ui.commitFrame(1);
                projected.clear();
                var guard = fault.mountGuard();
                var oldScope = fault.mountScope();
                var oldId = healthy.mountId();
                ui.runEventBatch(() -> {
                    fault.armed.set(true);
                    healthy.markDirty(DirtyDomain.SEMANTICS);
                });
                var commit = Objects.requireNonNull(ui.commitFrame(2));
                assertEquals(2, commit.commitVersion(), stage.name());
                assertTrue((commit.dirtyMaskProcessed() & DirtyDomain.SEMANTICS.mask()) != 0);
                assertTrue(oldScope.isDisposed());
                assertFalse(guard.isAlive());
                assertTrue(released.contains(fault));
                assertEquals(oldId, healthy.mountId());
                assertTrue(healthy.isMounted());
                assertEquals(1, failures.size());
                assertEquals("Injected " + stage, failures.getFirst().getMessage());
                assertTrue(fallback.isMounted());
                assertTrue(projected.contains(fallback));
                assertTrue(projected.contains(healthy));
                assertEquals(0, healthy.dirtyMask());
                fault.armed.set(false);
                assertFalse(ui.hasPendingWork());
            }
        }
    }

    /// A rejected fallback can escalate once to the enclosing boundary.
    @Test
    void escalation() {
        try (var ui = new UIRuntime()) {
            var broken = new Fault(STYLE_RESOLUTION);
            var inner = new ErrorBoundary(broken, ex -> { throw new IllegalStateException("Rejected"); });
            var replacement = new ContainerWidget();
            var outer = new ErrorBoundary(inner, ex -> replacement);
            ui.mount(outer);
            ui.commitFrame(0);
            broken.armed.set(true);
            ui.commitFrame(1);
            assertTrue(replacement.isMounted());
            assertFalse(inner.isMounted());
            assertFalse(broken.isMounted());
        }
    }

    /// A failed live fallback cannot be published by a subsequent idle frame.
    @Test
    void failedLiveFallbackStopsUntilReplacement() {
        try (var ui = new UIRuntime()) {
            var broken = new Fault(STYLE_RESOLUTION);
            var rejected = new ContainerWidget();
            ui.setLayoutHook((node, time) -> {
                if (node == rejected) throw new IllegalStateException("Bad fallback");
            });
            ui.mount(new ErrorBoundary(broken, ex -> rejected));
            var snapshot = ui.commitFrame(1);
            broken.armed.set(true);
            assertSame(snapshot, ui.commitFrame(2));
            assertFalse(rejected.isMounted());
            assertFalse(broken.isMounted());
            assertFalse(ui.hasPendingWork());
            assertNull(ui.commitFrame(3));
            assertSame(snapshot, ui.lastSnapshot());
            assertNotNull(ui.lastFailure());
            ui.mount(new ContainerWidget());
            assertEquals(2, Objects.requireNonNull(ui.commitFrame(4)).commitVersion());
            assertNull(ui.lastFailure());
        }
    }

    /// Root swap is provisional until the fallback and all downstream phases succeed.
    @Test
    void failedRootKeepsLastSnapshot() {
        try (var ui = new UIRuntime()) {
            var good = new ContainerWidget();
            ui.mount(good);
            var snapshot = ui.commitFrame(1);
            var broken = new Fault(STRUCTURAL_RECONCILIATION);
            broken.armed.set(true);
            var candidate = new ErrorBoundary(broken, ex -> { throw new IllegalStateException("Rejected"); });
            ui.mount(candidate);
            assertSame(snapshot, ui.commitFrame(2));
            assertSame(snapshot, ui.lastSnapshot());
            assertSame(good, ui.root());
            assertFalse(ui.hasPendingWork());
            assertNull(ui.commitFrame(3));
            assertTrue(good.isMounted());
            assertFalse(broken.isMounted());
            assertFalse(candidate.isMounted());
            assertEquals(1, ui.commitVersion());
            assertNotNull(ui.lastFailure());
            assertEquals(IDLE, ui.currentPhase());
        }
    }
}
