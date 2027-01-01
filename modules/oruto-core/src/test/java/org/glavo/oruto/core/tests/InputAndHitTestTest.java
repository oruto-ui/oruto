package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.core.input.EventPhase.*;
import static org.glavo.oruto.core.input.PointerAction.*;
import static org.glavo.oruto.core.input.PointerKind.*;
import static org.junit.jupiter.api.Assertions.*;

/// Black-box input tests over actual versioned layout and hit publication.
@NotNullByDefault
final class InputAndHitTestTest {
    /// Publishes a fixed logical viewport.
    private static UIRuntime mount(Widget root) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(120, 90), 1.25f, Color.TRANSPARENT);
        ui.mount(root);
        ui.commitFrame(0);
        return ui;
    }

    /// A pointer id outside the boxed integer cache.
    private static final int ID = 4_257;

    /// Constructs a sample tagged with the current presentation.
    private static PointerEvent sample(UIRuntime ui, PointerKind kind, PointerAction action, float x, float y) {
        return new PointerEvent(ID, kind, action, x, y, 12, ui.surfaceGeneration(), ui.commitVersion());
    }

    /// A failing cancellation callback cannot strand captures or hide subsequent failures.
    @Test
    void cancelAllReportsPointerFailures() {
        var root = new ContainerWidget();
        var first = new IllegalStateException("first");
        var second = new IllegalArgumentException("second");
        root.onPointer(AT_TARGET, cx -> {
            if (cx.event().action() == CANCEL) throw cx.event().pointerId() == ID ? second : first;
        });
        try (var ui = mount(root)) {
            var input = ui.inputDispatcher();
            input.setPointerCapture(ID, root, null);
            input.setPointerCapture(ID + 1, root, null);
            assertSame(first, assertThrows(IllegalStateException.class, input::cancelAllInteractions));
            assertArrayEquals(new Throwable[]{second}, first.getSuppressed());
            assertNull(input.capturedTarget(ID));
            assertNull(input.capturedTarget(ID + 1));
        }
    }

    /// Dismissal subscriptions can be released early and reject closed scopes.
    @Test
    void dismissalTracksScopeAndSubscription() {
        var dismissed = new AtomicInteger();
        try (var ui = mount(new ContainerWidget())) {
            var input = ui.inputDispatcher();
            var scope = new EffectScope();
            try (scope) {
                input.subscribeTransientDismiss(scope, dismissed::incrementAndGet);
                var subscription = input.subscribeTransientDismiss(scope, dismissed::incrementAndGet);
                input.dispatch(sample(ui, MOUSE, DOWN, 5, 5));
                assertEquals(2, dismissed.get());
                subscription.unsubscribe();
                input.dispatch(sample(ui, MOUSE, DOWN, 5, 5));
                assertEquals(3, dismissed.get());
            }
            assertThrows(IllegalStateException.class, () -> input.subscribeTransientDismiss(scope, dismissed::incrementAndGet));
            input.dispatch(sample(ui, MOUSE, DOWN, 5, 5));
            assertEquals(3, dismissed.get());
        }
    }

    /// One input instance travels through all listeners. Only an explicit copy outlives the cursor.
    @Test
    void routesAndInvalidates() {
        var root = new ContainerWidget();
        var parent = new ContainerWidget();
        var target = new ContainerWidget();
        root.children(parent.children(target));
        var order = new ArrayList<String>();
        var saved = new AtomicReference<RoutedEventContext<PointerEvent>>();
        var original = new AtomicReference<PointerEvent>();
        var copy = new AtomicReference<PointerEvent>();
        root.onPointer(CAPTURING, cx -> {
            order.add("root capture");
            saved.set(cx);
            original.set(cx.event());
            assertSame(root, cx.currentTarget());
            assertSame(target, cx.target());
            assertNull(cx.targetPartId());
        });
        parent.onPointer(CAPTURING, cx -> order.add("parent capture"));
        target.onPointer(AT_TARGET, cx -> {
            order.add("target");
            copy.set(cx.event().snapshot());
            assertSame(saved.get(), cx);
            assertSame(original.get(), cx.event());
            assertSame(target, cx.currentTarget());
        });
        parent.onPointer(BUBBLING, cx -> order.add("parent bubble"));
        root.onPointer(BUBBLING, cx -> {
            assertSame(original.get(), cx.event());
            assertSame(saved.get(), cx);
            order.add("root bubble");
        });
        try (var ui = mount(root)) {
            var pen = new PointerEvent(ID, PEN, StylusTool.ERASER, MOVE, 12, 20, 0.6f, 1, -3,
                    true, 2, 4, KeyEvent.ALT, 11, ui.surfaceGeneration(), ui.commitVersion());
            assertTrue(ui.inputDispatcher().dispatch(pen));
            assertEquals(List.of("root capture", "parent capture", "target", "parent bubble", "root bubble"), order);
            assertSame(pen, original.get());
            assertNotSame(pen, copy.get());
            assertEquals(StylusTool.ERASER, copy.get().tool());
            assertEquals(0.6f, copy.get().pressure());
            assertTrue(copy.get().momentumScroll());
            assertEquals(-3, copy.get().scrollDeltaY());
            assertEquals(KeyEvent.ALT, copy.get().modifiersMask());
            assertThrows(IllegalStateException.class, saved.get()::event);
            assertThrows(IllegalStateException.class, saved.get()::phase);
            assertThrows(IllegalStateException.class, saved.get()::stopPropagation);
            assertThrows(IllegalStateException.class, saved.get()::preventDefault);
        }
    }

    /// Stopping listeners preserves activation. Preventing activation preserves bubbling.
    @Test
    void propagationAndDefault() {
        for (boolean stop : List.of(false, true)) {
            var clicks = new AtomicInteger();
            var bubbles = new AtomicInteger();
            var button = Button.of("Activate", clicks::incrementAndGet);
            var root = new ContainerWidget().children(button);
            root.onPointer(CAPTURING, cx -> {
                if (stop) cx.stopPropagation();
                else cx.preventDefault();
                assertEquals(stop, cx.isPropagationStopped());
                assertNotEquals(stop, cx.isDefaultPrevented());
            });
            root.onPointer(BUBBLING, cx -> bubbles.incrementAndGet());
            try (var ui = mount(root)) {
                ui.inputDispatcher().dispatch(sample(ui, MOUSE, DOWN, 5, 5));
                ui.inputDispatcher().dispatch(sample(ui, MOUSE, UP, 5, 5));
                assertEquals(stop ? 1 : 0, clicks.get());
                assertEquals(stop ? 0 : 2, bubbles.get());
            }
        }
    }

    /// Crossing the edge of a thumb changes the target part within the mouse click tolerance.
    @Test void clickPartIdentity() {
        var slider = org.glavo.oruto.core.control.RangeSlider.of(0, 10, 1, 2, 8);
        var counts = new ArrayList<Integer>();
        slider.onPointer(AT_TARGET, cx -> {
            if (cx.event().action() == DOWN) counts.add(cx.clickCount());
        });
        try (var ui = mount(slider)) {
            var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            var thumb = Objects.requireNonNull(frame.entry(slider,
                    org.glavo.oruto.core.control.RangeSlider.LOWER_THUMB)).worldBounds();
            for (float x : new float[]{thumb.maxX() - 1, thumb.maxX() - 1, thumb.maxX() + 1}) {
                ui.inputDispatcher().dispatch(sample(ui, MOUSE, DOWN, x, thumb.centerY()));
                ui.inputDispatcher().dispatch(sample(ui, MOUSE, UP, x, thumb.centerY()));
            }
            assertEquals(List.of(1, 2, 1), counts);
        }
    }

    /// A translucent overlay receives events before the opaque receiver behind it.
    @Test
    void translucentPassThrough() {
        var order = new ArrayList<Integer>();
        var below = BoxWidget.create().size(40, 30).onPointer(AT_TARGET, cx -> order.add(1));
        var above = BoxWidget.create().size(40, 30).onPointer(AT_TARGET, cx -> order.add(2))
                .hitTestPolicy(HitTestPolicy.TRANSLUCENT);
        try (var ui = mount(StackWidget.create().children(below, above))) {
            ui.inputDispatcher().dispatch(sample(ui, MOUSE, DOWN, 5, 5));
            assertEquals(List.of(2, 1), order);
        }
    }

    /// A ten-unit target gains seventeen units of touch reach on each side.
    @Test
    void touchSlopAndHover() {
        var left = BoxWidget.create().size(10, 10).touchSlopEnabled(true).hitTestPolicy(HitTestPolicy.OPAQUE);
        var right = BoxWidget.create().size(10, 10).touchSlopEnabled(true).hitTestPolicy(HitTestPolicy.OPAQUE);
        try (var ui = mount(RowWidget.create().gap(14).children(left, right))) {
            var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertEquals(ui.commitVersion(), frame.commitVersion());
            assertEquals(ui.surfaceGeneration(), frame.surfaceGeneration());
            assertEquals(1.25f, frame.scaleFactor());
            assertNull(frame.hitTest(13, 4, MOUSE));
            assertNull(frame.hitTest(13, 4, PEN));
            assertSame(left, Objects.requireNonNull(frame.hitTest(13, 4, TOUCH)).widget());
            assertSame(right, Objects.requireNonNull(frame.hitTest(19, 4, TOUCH)).widget());
            assertSame(left, Objects.requireNonNull(frame.hitTest(4, 26, TOUCH)).widget());
            assertNull(frame.hitTest(4, 28, TOUCH));
            ui.inputDispatcher().dispatch(sample(ui, TOUCH, DOWN, 4, 4));
            ui.inputDispatcher().dispatch(sample(ui, TOUCH, UP, 4, 4));
            assertEquals(0, left.pseudoStateMask() & PseudoState.HOVERED.mask());
            ui.inputDispatcher().dispatch(sample(ui, PEN, MOVE, 4, 4));
            assertNotEquals(0, left.pseudoStateMask() & PseudoState.HOVERED.mask());
            ui.inputDispatcher().dispatch(sample(ui, PEN, LEAVE, 4, 4));
            assertEquals(0, left.pseudoStateMask() & PseudoState.HOVERED.mask());
        }
    }

    /// Slop never escapes a parent clip or a modal barrier covering the target.
    @Test
    void clipsAndBarriers() {
        var small = BoxWidget.create().size(10, 10).hitTestPolicy(HitTestPolicy.OPAQUE).touchSlopEnabled(true);
        var clip = BoxWidget.create().size(10, 10).clipContent(true).child(small);
        var barrier = BoxWidget.create().size(10, 10).hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
        var root = StackWidget.create().children(clip);
        try (var ui = mount(root)) {
            assertNull(Objects.requireNonNull(ui.lastHitTestSnapshot()).hitTest(16, 5, TOUCH));
            clip.clipContent(false);
            ui.commitFrame(1);
            assertSame(small, Objects.requireNonNull(ui.lastHitTestSnapshot().hitTest(16, 5, TOUCH)).widget());
            root.children(clip, barrier);
            ui.commitFrame(2);
            var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertNull(frame.hitTest(16, 5, TOUCH));
            assertSame(barrier, Objects.requireNonNull(frame.hitTest(5, 5, TOUCH)).widget());
        }
    }

    /// A delayed sample cannot activate whatever happened to replace its target.
    @Test
    void staleClicks() {
        var deliveries = new AtomicInteger();
        var below = BoxWidget.create().size(30, 30).onPointer(AT_TARGET, cx -> deliveries.incrementAndGet());
        var above = BoxWidget.create().size(30, 30).onPointer(AT_TARGET, cx -> deliveries.incrementAndGet());
        var stack = StackWidget.create().children(below, above);
        try (var ui = mount(stack)) {
            var dispatch = ui.inputDispatcher();
            var prior = sample(ui, MOUSE, DOWN, 8, 8);
            StackWidget.offset(above, 40, 0);
            ui.commitFrame(1);
            assertFalse(dispatch.dispatch(prior));
            var relocated = sample(ui, MOUSE, DOWN, 50, 8);
            stack.children(below);
            ui.commitFrame(2);
            assertFalse(dispatch.dispatch(relocated));
            var enabled = sample(ui, MOUSE, DOWN, 8, 8);
            below.disabled(true);
            assertFalse(dispatch.dispatch(enabled));
            ui.commitFrame(3);
            assertFalse(dispatch.dispatch(enabled));
            below.disabled(false);
            ui.commitFrame(4);
            var available = sample(ui, MOUSE, DOWN, 8, 8);
            var modal = BoxWidget.create().size(30, 30).hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            stack.children(below, modal);
            ui.commitFrame(5);
            assertFalse(dispatch.dispatch(available));
            stack.children(below);
            ui.commitFrame(6);
            var oldSurface = sample(ui, MOUSE, DOWN, 8, 8);
            ui.replaceSurface();
            ui.commitFrame(7);
            assertFalse(dispatch.dispatch(oldSurface));
            assertEquals(0, deliveries.get());
            assertTrue(dispatch.dispatch(sample(ui, MOUSE, DOWN, 8, 8)));
            assertEquals(1, deliveries.get());
        }
    }

    /// A touch can press and release in the extended hit area without causing mouse hover.
    @Test
    void touchButton() {
        var clicks = new AtomicInteger();
        var button = Button.of("Click", clicks::incrementAndGet);
        button.touchSlopEnabled(true);
        try (var ui = mount(StackWidget.create().children(button))) {
            var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            var bounds = Objects.requireNonNull(frame.entry(button, null)).worldBounds();
            float x = bounds.centerX(), y = bounds.maxY() + 2;
            assertNull(frame.hitTest(x, y, MOUSE));
            assertTrue(ui.inputDispatcher().dispatch(sample(ui, TOUCH, DOWN, x, y)));
            assertTrue(ui.inputDispatcher().dispatch(sample(ui, TOUCH, UP, x, y)));
            assertEquals(1, clicks.get());
            assertEquals(0, button.pseudoStateMask() & PseudoState.HOVERED.mask());
        }
    }

    /// Moving a pressed button underneath a delayed release cannot create an activation.
    @Test
    void staleCapturedRelease() {
        var clicks = new AtomicInteger();
        var button = Button.of("Go", clicks::incrementAndGet);
        try (var ui = mount(StackWidget.create().children(button))) {
            var dispatch = ui.inputDispatcher();
            dispatch.dispatch(sample(ui, MOUSE, DOWN, 10, 10));
            var stale = sample(ui, MOUSE, UP, 84, 10);
            assertNotNull(dispatch.capturedTarget(ID));
            StackWidget.offset(button, 30, 0);
            ui.commitFrame(1);
            assertFalse(dispatch.dispatch(stale));
            assertNull(dispatch.capturedTarget(ID));
            assertEquals(0, clicks.get());
            assertEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
            dispatch.dispatch(sample(ui, MOUSE, DOWN, 40, 10));
            button.disabled(true);
            assertFalse(dispatch.dispatch(sample(ui, MOUSE, UP, 40, 10)));
            assertNull(dispatch.capturedTarget(ID));
            assertEquals(0, clicks.get());
            assertEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
        }
    }

    /// Teardown delivers exactly one cancellation even when the last move was off-surface.
    @Test
    void captureAndUnmount() {
        var actions = new ArrayList<PointerAction>();
        var target = BoxWidget.create().size(20, 20);
        var stack = StackWidget.create().children(target);
        try (var ui = mount(stack)) {
            var dispatch = ui.inputDispatcher();
            target.onPointer(AT_TARGET, cx -> {
                var event = cx.event();
                actions.add(event.action());
                if (event.action() == DOWN) dispatch.setPointerCapture(event.pointerId(), target, null);
                if (event.action() == CANCEL) assertEquals(150, event.x());
            });
            ui.commitFrame(1);
            dispatch.dispatch(sample(ui, MOUSE, DOWN, 4, 4));
            assertEquals(new FocusTarget(target), dispatch.capturedTarget(ID));
            dispatch.dispatch(sample(ui, MOUSE, MOVE, 150, 50));
            stack.children(new ContainerWidget());
            ui.commitFrame(2);
            assertNull(dispatch.capturedTarget(ID));
            assertEquals(List.of(DOWN, MOVE, CANCEL), actions);
        }
    }

    /// Exercises a full idle-to-event turn on a deep route with a preallocated sample.
    @Test
    void zeroMoveAllocation() {
        var counter = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        assertTrue(counter.isThreadAllocatedMemorySupported());
        if (!counter.isThreadAllocatedMemoryEnabled()) counter.setThreadAllocatedMemoryEnabled(true);
        var events = new AtomicInteger();
        Widget root = new ContainerWidget().onPointer(AT_TARGET, cx -> events.incrementAndGet());
        for (int i = 0; i < 20; i++) root = new ContainerWidget().children(root);
        root.onPointer(CAPTURING, cx -> events.incrementAndGet());
        root.onPointer(BUBBLING, cx -> events.incrementAndGet());
        try (var ui = mount(root)) {
            var dispatcher = ui.inputDispatcher();
            var event = sample(ui, MOUSE, MOVE, 8, 8);
            assertTrue(counter.getCurrentThreadAllocatedBytes() >= 0);
            dispatchMany(dispatcher, event, 30_000);
            long start = counter.getCurrentThreadAllocatedBytes();
            dispatchMany(dispatcher, event, 10_000);
            long allocated = counter.getCurrentThreadAllocatedBytes() - start;
            assertEquals(120_000, events.get());
            assertEquals(0L, allocated);
        }
    }

    /// Keeps measured and warmup call sites identical.
    private static void dispatchMany(InputDispatcher dispatcher, PointerEvent event, int count) {
        for (int i = 0; i < count; i++) dispatcher.dispatch(event);
    }

    /// Touch slop on a child inside a ScrollView or a RangeSlider thumb must beat the parent's direct box hit.
    @Test
    void touchSlopInsideScrollViewAndRangeSlider() {
        var button = Button.of("Go").touchSlopEnabled(true);
        var scroll = org.glavo.oruto.core.widgets.ScrollViewWidget.of(
                org.glavo.oruto.core.widgets.ColumnWidget.create().children(button));
        scroll.hitTestPolicy(HitTestPolicy.OPAQUE);
        try (var ui = mount(scroll)) {
            var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            var bounds = Objects.requireNonNull(frame.entry(button, null)).worldBounds();
            var hit = frame.hitTest(bounds.centerX(), bounds.maxY() + 2, TOUCH);
            assertNotNull(hit);
            assertSame(button, hit.widget());
        }
        var slider = org.glavo.oruto.core.control.RangeSlider.of(0, 10, 1, 2, 8);
        try (var ui = mount(slider)) {
            var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            var thumb = Objects.requireNonNull(frame.entry(slider, org.glavo.oruto.core.control.RangeSlider.LOWER_THUMB)).worldBounds();
            var hit = frame.hitTest(thumb.centerX(), thumb.maxY() + 2, TOUCH);
            assertNotNull(hit);
            assertSame(slider, hit.widget());
            assertSame(org.glavo.oruto.core.control.RangeSlider.LOWER_THUMB, hit.partId());
        }
    }

    /// A translucent overlay above a focused TextInput must let clicks through without clearing focus prematurely.
    @Test
    void translucentPassThroughPreservesFocus() {
        var field = org.glavo.oruto.core.control.TextInput.of("hello");
        var glass = BoxWidget.create().size(180, 40).hitTestPolicy(HitTestPolicy.TRANSLUCENT);
        var root = StackWidget.create().children(field, glass);
        try (var ui = mount(root)) {
            ui.focusManager().requestFocus(new FocusTarget(field), true);
            assertSame(field, Objects.requireNonNull(ui.focusManager().currentFocus()).widget());
            ui.inputDispatcher().dispatch(sample(ui, MOUSE, DOWN, 10, 10));
            ui.inputDispatcher().dispatch(sample(ui, MOUSE, UP, 10, 10));
            assertSame(field, Objects.requireNonNull(ui.focusManager().currentFocus()).widget());
        }
    }
}
