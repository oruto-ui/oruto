package org.glavo.oruto.devtools.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.EventRouteKind;
import org.glavo.oruto.core.input.EventRouteTrace;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.LogicalKey;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleOrigin;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.devtools.DevToolsTelemetry;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Exercises the DevTools Events tab tracer, ring-buffer bounding, hop-click selection sync,
/// style cascade inspector rendering, and clean detachment on session close.
@NotNullByDefault
final class DevToolsEventsAndCascadeTest {
    /// Dispatches a pointer down event at the center of {@code widget}.
    private static void pointerDown(HeadlessTestPlatform app, Widget widget, long timestampNanos) {
        var ui = app.runtime();
        var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
        var box = Objects.requireNonNull(hits.entry(widget, null)).worldBounds();
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                box.centerX(), box.centerY(), timestampNanos, hits.surfaceGeneration(), hits.commitVersion()));
    }

    /// Dispatches a pointer move event at the center of {@code widget}.
    private static void pointerMove(HeadlessTestPlatform app, Widget widget, long timestampNanos) {
        var ui = app.runtime();
        var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
        var box = Objects.requireNonNull(hits.entry(widget, null)).worldBounds();
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.MOVE,
                box.centerX(), box.centerY(), timestampNanos, hits.surfaceGeneration(), hits.commitVersion()));
    }

    /// Verifies capture toggles cleanly with Events tab activation and detaches on close.
    @Test
    void eventTracingLifecycleAndCleanup() {
        var target = BoxWidget.create().fixedSize(80, 40);
        target.onPointer(EventPhase.AT_TARGET, cx -> cx.preventDefault());
        var root = ColumnWidget.create().children(target);

        try (var app = HeadlessTestPlatform.create(new Size(960, 500), 1, Color.WHITE);
             var tools = DevToolsSession.attach(app.runtime(), (_, _, _, _, _) -> true, root)) {
            app.mount(tools.rootWidget());
            app.commit();

            // Disabled while closed.
            assertFalse(tools.state().eventTracing().peek());
            assertNull(app.runtime().inputDispatcher().eventTraceListener());

            // Still disabled on Tree tab.
            tools.setOpen(true);
            app.commit();
            assertFalse(tools.state().eventTracing().peek());
            assertNull(app.runtime().inputDispatcher().eventTraceListener());

            // Enabled automatically upon opening Events tab (index 4).
            tools.setActiveTab(4);
            app.commit();
            assertTrue(tools.state().eventTracing().peek());
            assertNotNull(app.runtime().inputDispatcher().eventTraceListener());
            assertEquals(0, app.runtime().activeTickers());

            // Move/hover is hidden by default, while DOWN is visible.
            pointerMove(app, target, 100L);
            pointerDown(app, target, 200L);
            assertEquals(2, tools.telemetry().eventTraceCount());
            assertTrue(tools.state().hidePointerMoveHover().peek());
            assertEquals(1, tools.filteredEventTraces().size());
            assertEquals(EventRouteKind.POINTER, tools.filteredEventTraces().getFirst().kind());

            // Turning off hidePointerMoveHover exposes the MOVE trace.
            tools.setHidePointerMoveHover(false);
            assertEquals(2, tools.filteredEventTraces().size());

            // Pause detaches listener without clearing buffer.
            tools.setEventTracingPaused(true);
            assertFalse(tools.state().eventTracing().peek());
            assertNull(app.runtime().inputDispatcher().eventTraceListener());
            pointerDown(app, target, 300L);
            assertEquals(2, tools.telemetry().eventTraceCount());

            // Kind filtering isolates KEY vs POINTER traces.
            tools.setEventTracingPaused(false);
            tools.setHidePointerMoveHover(true);
            target.focusable(true);
            app.runtime().focusManager().requestFocus(new FocusTarget(target, null), false);
            app.runtime().inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.A,
                    LogicalKey.named(PhysicalKey.A), null, false, null, 0, 400L));
            tools.setEventKindFilter(EventRouteKind.POINTER, false);
            assertTrue(tools.filteredEventTraces().stream().allMatch(t -> t.kind() == EventRouteKind.KEY));

            // Clear empties buffer and resets expansion state.
            tools.setExpandedEventTrace(1L);
            tools.clearEventTraces();
            assertEquals(0, tools.telemetry().eventTraceCount());
            assertNull(tools.state().expandedEventTrace().peek());
        }

        // Verify explicit close detaches listener cleanly.
        try (var app = HeadlessTestPlatform.create(new Size(960, 500), 1, Color.WHITE)) {
            var tools = DevToolsSession.attach(app.runtime(), (_, _, _, _, _) -> true,
                    BoxWidget.create().fixedSize(80, 40));
            app.mount(tools.rootWidget());
            tools.setOpen(true);
            tools.setActiveTab(4);
            app.commit();
            assertNotNull(app.runtime().inputDispatcher().eventTraceListener());
            tools.close();
            assertFalse(tools.state().eventTracing().peek());
            assertNull(app.runtime().inputDispatcher().eventTraceListener());
        }
    }

    /// Verifies the telemetry ring buffer never exceeds its configured capacity (default 256).
    @Test
    void telemetryRingBufferIsBounded() {
        var telemetry = new DevToolsTelemetry();
        assertEquals(DevToolsTelemetry.DEFAULT_EVENT_TRACE_CAPACITY, telemetry.eventTraceCapacity());
        assertEquals(256, DevToolsTelemetry.DEFAULT_EVENT_TRACE_CAPACITY);

        for (int i = 1; i <= 300; i++) {
            telemetry.recordEventTrace(new EventRouteTrace(
                    i, i * 10L, EventRouteKind.KEY, "Key DOWN " + i,
                    null, false, false, null, null, java.util.List.of()));
        }
        assertEquals(256, telemetry.eventTraceCount());
        var traces = telemetry.eventTraces();
        assertEquals(300L, traces.getFirst().sequence());
        assertEquals(45L, traces.getLast().sequence());
    }

    /// Verifies clicking a trace row expands its hop timeline and clicking a hop selects that widget.
    @Test
    void clickingHopSelectsWidgetInInspector() {
        var leaf = BoxWidget.create().fixedSize(80, 40);
        leaf.semanticName("TargetLeaf");
        leaf.onPointer(EventPhase.AT_TARGET, cx -> cx.preventDefault());
        var root = ColumnWidget.create().children(leaf);

        try (var app = HeadlessTestPlatform.create(new Size(960, 500), 1, Color.WHITE);
             var tools = DevToolsSession.attach(app.runtime(), (_, _, _, _, _) -> true, root)) {
            app.mount(tools.rootWidget());
            tools.setOpen(true);
            tools.setActiveTab(4);
            app.commit();

            pointerDown(app, leaf, 500L);
            app.commit();
            var filtered = tools.filteredEventTraces();
            assertEquals(1, filtered.size());
            var trace = filtered.getFirst();

            // Click first row in the virtualized EventRows list (below toolbar, tabs, and 2 control bars).
            app.click(820, 158);
            app.commit();
            var expanded = tools.state().expandedEventTrace().peek();
            assertEquals(trace.sequence(), expanded);

            // Locate the AT_TARGET hop row for `leaf` and click it to select `leaf` in the Inspector.
            int hopIndex = -1;
            for (int i = 0; i < trace.hops().size(); i++) {
                if (trace.hops().get(i).widgetId().equals(leaf.mountId())) {
                    hopIndex = i;
                    break;
                }
            }
            assertTrue(hopIndex >= 0);
            app.click(820, 158 + (hopIndex + 1) * 21);
            app.commit();
            assertEquals(leaf.mountId(), tools.state().selection().peek());
            assertSame(leaf, tools.selected());
        }
    }

    /// Verifies the Styles tab renders cascade origin traces, filter toggles, and ThemeScope metadata without leaks.
    @Test
    void inspectorStyleCascadeTabRendersAndFiltersCleanly() {
        var child = BoxWidget.create().fixedSize(80, 40).style(s -> s
                .variant(v -> v.opacity(0.4f).pseudo(PseudoState.HOVERED, h -> h.opacity(0.7f)))
                .opacity(0.9f));
        var root = ColumnWidget.create().children(child);

        try (var app = HeadlessTestPlatform.create(new Size(960, 500), 1, Color.WHITE);
             var tools = DevToolsSession.attach(app.runtime(), (_, _, _, _, _) -> true, root)) {
            app.mount(tools.rootWidget());
            tools.setOpen(true);
            tools.select(child);
            tools.setActiveTab(1);
            tools.setStyleOverriddenOnly(true);
            tools.setStyleNonDefaultOnly(true);
            tools.setStyleFilterQuery("opacity");
            app.commit();

            var cascade = child.inspectStyleCascade();
            var opacity = cascade.stream().filter(t -> t.key() == StyleKey.OPACITY).findFirst().orElseThrow();
            assertEquals(StyleOrigin.INLINE_OVERRIDE, opacity.winningOrigin());
            assertTrue(opacity.candidates().size() >= 2);
            assertEquals(0, app.runtime().activeTickers());
            assertNull(app.runtime().lastFailure());
        }
    }
}
