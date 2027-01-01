package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.EventRouteHop;
import org.glavo.oruto.core.input.EventRouteKind;
import org.glavo.oruto.core.input.EventRouteTrace;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.LogicalKey;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies zero-overhead detached routing and complete hop attribution when event tracing is enabled.
@NotNullByDefault
final class EventRouteTraceTest {
    /// Creates a laid-out headless runtime for {@code root}.
    private static UIRuntime window(Widget root) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(320, 200), 1f, Color.WHITE);
        ui.mount(root);
        ui.commitFrame(0);
        return ui;
    }

    /// Dispatches a pointer down event at the center of {@code widget}.
    private static void pointerDown(UIRuntime ui, Widget widget, long timestampNanos) {
        var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
        var box = Objects.requireNonNull(hits.entry(widget, null)).worldBounds();
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                box.centerX(), box.centerY(), timestampNanos, hits.surfaceGeneration(), hits.commitVersion()));
    }

    /// Ensures detached tracing invokes no listener and preserves normal dispatch semantics.
    @Test
    void detachedListenerIsNotInvoked() {
        var child = BoxWidget.create().fixedSize(80, 40);
        var root = ColumnWidget.create().children(child);
        var traces = new ArrayList<EventRouteTrace>();
        child.onPointer(EventPhase.AT_TARGET, cx -> cx.preventDefault());

        try (var ui = window(root)) {
            assertNull(ui.inputDispatcher().eventTraceListener());
            pointerDown(ui, child, 100L);
            assertTrue(traces.isEmpty());

            ui.inputDispatcher().setEventTraceListener(traces::add);
            assertNotNull(ui.inputDispatcher().eventTraceListener());
            pointerDown(ui, child, 200L);
            assertEquals(1, traces.size());

            ui.inputDispatcher().setEventTraceListener(null);
            pointerDown(ui, child, 300L);
            assertEquals(1, traces.size());
        }
    }

    /// Verifies CAPTURING -> AT_TARGET -> BUBBLING -> OBSERVE hop order and exact stop/prevent attribution.
    @Test
    void capturesHopOrderAndStopOrPreventAttribution() {
        var leaf = BoxWidget.create().fixedSize(80, 40);
        leaf.semanticName("LeafButton");
        var middle = ColumnWidget.create().children(leaf);
        middle.semanticName("MiddlePanel");
        var root = ColumnWidget.create().children(middle);
        root.semanticName("RootView");

        root.onPointer(EventPhase.CAPTURING, _ -> {});
        root.onPointerObserved(_ -> {});
        middle.onPointer(EventPhase.BUBBLING, cx -> cx.stopPropagation());
        leaf.onPointer(EventPhase.AT_TARGET, cx -> cx.preventDefault());

        var traces = new ArrayList<EventRouteTrace>();
        org.glavo.oruto.core.MountId leafId;
        try (var ui = window(root)) {
            leafId = leaf.mountId();
            ui.inputDispatcher().setEventTraceListener(traces::add);
            pointerDown(ui, leaf, 1000L);
        }

        assertEquals(1, traces.size());
        var trace = traces.getFirst();
        assertEquals(EventRouteKind.POINTER, trace.kind());
        assertEquals(1000L, trace.timestampNanos());
        assertEquals(leafId, trace.targetId());
        assertTrue(trace.consumed());
        assertTrue(trace.defaultPrevented());
        assertEquals(leafId, trace.consumedByWidgetId());
        assertEquals(EventPhase.AT_TARGET, trace.consumedPhase());

        var hops = trace.hops();
        assertThrows(UnsupportedOperationException.class, hops::clear);
        assertEquals(List.of(
                        EventPhase.CAPTURING,
                        EventPhase.CAPTURING,
                        EventPhase.AT_TARGET,
                        EventPhase.BUBBLING,
                        EventPhase.BUBBLING),
                hops.stream().map(EventRouteHop::phase).toList());

        assertTrue(hops.get(0).listenerInvoked());
        assertEquals("RootView", hops.get(0).semanticName());
        assertFalse(hops.get(1).listenerInvoked());
        assertTrue(hops.get(2).preventedHere());
        assertFalse(hops.get(2).stoppedHere());
        assertTrue(hops.get(3).stoppedHere());
        assertTrue(hops.get(4).observing());
        assertTrue(hops.get(4).listenerInvoked());
    }

    /// Verifies stopPropagation during capturing terminates traversal and attributes the capturing widget.
    @Test
    void stopPropagationInCapturingShortCircuitsRoute() {
        var leaf = BoxWidget.create().fixedSize(80, 40);
        leaf.hitTestPolicy(HitTestPolicy.OPAQUE);
        var root = ColumnWidget.create().children(leaf);
        root.onPointer(EventPhase.CAPTURING, cx -> cx.stopPropagation());
        leaf.onPointer(EventPhase.AT_TARGET, _ -> fail("Leaf listener must not run"));

        var traces = new ArrayList<EventRouteTrace>();
        org.glavo.oruto.core.MountId rootId;
        try (var ui = window(root)) {
            rootId = root.mountId();
            ui.inputDispatcher().setEventTraceListener(traces::add);
            pointerDown(ui, leaf, 500L);
        }

        assertEquals(1, traces.size());
        var trace = traces.getFirst();
        assertTrue(trace.consumed());
        assertFalse(trace.defaultPrevented());
        assertEquals(rootId, trace.consumedByWidgetId());
        assertEquals(EventPhase.CAPTURING, trace.consumedPhase());
        assertEquals(1, trace.hops().size());
        assertTrue(trace.hops().getFirst().stoppedHere());
    }

    /// Verifies pre-routing keyFilter and AcceleratorRouter consumption emit explicit diagnostic traces.
    @Test
    void recordsPreRoutingKeyFilterAndAcceleratorConsumption() {
        var root = BoxWidget.create().fixedSize(120, 80);
        root.focusable(true);
        root.accelerator(KeyboardAccelerator.of(PhysicalKey.K, KeyEvent.CTRL), () -> {});

        var traces = new ArrayList<EventRouteTrace>();
        try (var ui = window(root)) {
            ui.focusManager().requestFocus(new FocusTarget(root, null), false);
            ui.inputDispatcher().setEventTraceListener(traces::add);

            ui.inputDispatcher().setKeyFilter(e -> e.physicalKey() == PhysicalKey.F12);
            var f12 = new KeyEvent(KeyAction.DOWN, PhysicalKey.F12, LogicalKey.named(PhysicalKey.F12),
                    null, false, null, 0, 100L);
            assertTrue(ui.inputDispatcher().dispatch(f12));
            assertEquals(1, traces.size());
            assertEquals(EventRouteKind.KEY, traces.getLast().kind());
            assertTrue(traces.getLast().consumed());
            assertTrue(traces.getLast().eventSummary().contains("keyFilter"));

            ui.inputDispatcher().setKeyFilter(null);
            var ctrlK = new KeyEvent(KeyAction.DOWN, PhysicalKey.K, LogicalKey.named(PhysicalKey.K),
                    null, false, null, KeyEvent.CTRL, 200L);
            assertTrue(ui.inputDispatcher().dispatch(ctrlK));
            assertEquals(2, traces.size());
            assertEquals(EventRouteKind.KEY, traces.getLast().kind());
            assertTrue(traces.getLast().consumed());
            assertTrue(traces.getLast().defaultPrevented());
            assertTrue(traces.getLast().eventSummary().contains("accelerator"));
        }
    }

    /// Verifies target exclusion predicate suppresses traces for matching widgets.
    @Test
    void exclusionPredicateSkipsMatchingTarget() {
        var excluded = BoxWidget.create().fixedSize(60, 40);
        excluded.hitTestPolicy(HitTestPolicy.OPAQUE);
        var included = BoxWidget.create().fixedSize(60, 40);
        included.hitTestPolicy(HitTestPolicy.OPAQUE);
        var root = ColumnWidget.create().children(excluded, included);

        var traces = new ArrayList<EventRouteTrace>();
        org.glavo.oruto.core.MountId includedId;
        try (var ui = window(root)) {
            includedId = included.mountId();
            ui.inputDispatcher().setEventTraceExclusion(w -> w == excluded);
            ui.inputDispatcher().setEventTraceListener(traces::add);
            pointerDown(ui, excluded, 10L);
            pointerDown(ui, included, 20L);
        }

        assertEquals(1, traces.size());
        assertEquals(includedId, traces.getFirst().targetId());
    }
}
