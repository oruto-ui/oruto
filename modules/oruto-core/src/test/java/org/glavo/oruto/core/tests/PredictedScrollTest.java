package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies that scroll revisions identify committed input geometry.
@NotNullByDefault
final class PredictedScrollTest {
    /// Publishes a viewport with room for a scrolling target and a fixed overlay.
    private static UIRuntime mount(Widget root) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(180, 60), 1, Color.TRANSPARENT);
        ui.mount(root);
        ui.commitFrame(0);
        return ui;
    }

    /// Samples an unpredicted mouse event at the most recent publication.
    private static PointerEvent sample(UIRuntime ui, PointerAction action, float x) {
        return new PointerEvent(1, PointerKind.MOUSE, action, x, 10, 1, ui.surfaceGeneration(), ui.commitVersion());
    }

    /// Multiple movements advance once, reverted movements and failed commits never do.
    @Test
    void atomicRevision() {
        var left = ScrollViewWidget.of(BoxWidget.create().size(80, 80));
        var right = ScrollViewWidget.of(BoxWidget.create().size(80, 80));
        try (var ui = mount(StackWidget.create().children(left, right))) {
            assertEquals(0, ui.scrollEpoch());
            left.scrollTo(1, 0);
            right.scrollTo(0, 20_000_000);
            ui.commitFrame(1);
            assertEquals(1, ui.scrollEpoch());
            left.scrollTo(2, 0).scrollTo(1, 0);
            ui.commitFrame(2);
            var before = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertEquals(1, before.scrollEpoch());
            right.scrollBy(0, 0.5);
            ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> {
                throw new IllegalStateException("Reject candidate");
            });
            assertThrows(IllegalStateException.class, () -> ui.commitFrame(3));
            assertSame(before, ui.lastHitTestSnapshot());
            assertEquals(1, ui.scrollEpoch());
            ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> {});
            ui.commitFrame(4);
            assertEquals(2, ui.scrollEpoch());
            assertEquals(1, before.scrollEpoch());
        }
    }

    /// Rebased slot coordinates may remain identical across an absolute document seek.
    @Test
    void virtualOrigin() {
        var list = VirtualListWidget.of(Signal.of(List.of(1, 2, 3, 4)), i -> i,
                (item, index) -> BoxWidget.create().height(10_000_000), 10_000_000);
        try (var ui = mount(list)) {
            list.scrollTo(0.5);
            ui.commitFrame(1);
            long epoch = ui.scrollEpoch();
            double local = list.localScrollOffset();
            list.scrollTo(20_000_000.5);
            ui.commitFrame(2);
            assertEquals(20_000_000.5, list.scrollOffset());
            assertEquals(local, list.localScrollOffset());
            assertEquals(epoch + 1, ui.scrollEpoch());
        }
    }

    /// A release over the original receiver must still cancel speculative capture.
    @Test
    void cancelPredictedRelease() {
        var clicks = new AtomicInteger();
        var cancellations = new AtomicInteger();
        var button = Button.of("Action", clicks::incrementAndGet);
        button.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.CANCEL) cancellations.incrementAndGet();
        });
        var viewport = ScrollViewWidget.of(button).scrollTo(0, 1);
        try (var ui = mount(viewport)) {
            var dispatch = ui.inputDispatcher();
            var down = sample(ui, PointerAction.DOWN, 10);
            assertEquals(0, down.predictedScrollEpoch());
            var predicted = down.withPredictedScrollEpoch(ui.scrollEpoch());
            assertEquals(1, predicted.snapshot().predictedScrollEpoch());
            assertFalse(dispatch.dispatch(predicted));
            assertNull(dispatch.capturedTarget(1));
            assertTrue(dispatch.dispatch(down));
            assertNotNull(dispatch.capturedTarget(1));
            assertFalse(dispatch.dispatch(sample(ui, PointerAction.UP, 10).withPredictedScrollEpoch(3)));
            assertNull(dispatch.capturedTarget(1));
            assertEquals(1, cancellations.get());
            assertEquals(0, clicks.get());
            assertEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
            assertTrue(dispatch.dispatch(down));
            assertTrue(dispatch.dispatch(sample(ui, PointerAction.UP, 10)));
            assertEquals(1, clicks.get());
        }
    }

    /// An unchanged hit identity cannot validate changed scroll ancestors. Fixed overlays stay interactive.
    @Test
    void nestedViewports() {
        var clicks = new AtomicInteger();
        var inner = ScrollViewWidget.of(Button.of("Inside", clicks::incrementAndGet));
        inner.fixedSize(80, 50);
        var outer = ScrollViewWidget.of(inner);
        var fixed = StackWidget.offset(Button.of("Fixed", clicks::incrementAndGet), 90, 0);
        try (var ui = mount(StackWidget.create().children(outer, fixed))) {
            var dispatch = ui.inputDispatcher();
            var stale = sample(ui, PointerAction.DOWN, 10);
            var outside = sample(ui, PointerAction.DOWN, 100).withPredictedScrollEpoch(1);
            outer.scrollTo(0, 2);
            ui.commitFrame(1);
            assertFalse(dispatch.dispatch(stale));
            assertTrue(dispatch.dispatch(outside));
            assertTrue(dispatch.dispatch(sample(ui, PointerAction.UP, 100).withPredictedScrollEpoch(1)));
            assertEquals(1, clicks.get());
            assertTrue(dispatch.dispatch(sample(ui, PointerAction.DOWN, 10)));
            var release = sample(ui, PointerAction.UP, 10);
            inner.scrollBy(0.5, 0);
            ui.commitFrame(2);
            assertFalse(dispatch.dispatch(release));
            assertNull(dispatch.capturedTarget(1));
            assertEquals(1, clicks.get());
        }
    }
}
