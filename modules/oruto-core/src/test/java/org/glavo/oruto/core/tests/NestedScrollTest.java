package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.ScrollPhase;
import org.glavo.oruto.core.input.ScrollSource;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.scroll.NestedScrollConnection;
import org.glavo.oruto.core.scroll.NestedScrollDelta;
import org.glavo.oruto.core.scroll.NestedScrollSource;
import org.glavo.oruto.core.scroll.NestedScrollVelocity;
import org.glavo.oruto.core.scroll.ScrollBehavior;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests four-phase {@link NestedScrollConnection} ordering, clamping, input sources,
/// fling residual velocity handoff, and {@code scrollChaining(false)} isolation.
@NotNullByDefault
final class NestedScrollTest {
    /// Creates a baseline environment with in-memory fonts.
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Helper dispatching a pointer event against the current hit-test snapshot.
    private static void send(HeadlessTestPlatform h, PointerEvent event) {
        h.runtime().inputDispatcher().dispatch(event);
        h.commit();
    }

    /// Helper constructing a canonical scroll wheel or trackpad sample against the current snapshot.
    private static PointerEvent scrollEvent(HeadlessTestPlatform h, float x, float y, float dx, float dy, long t,
                                            boolean precise, boolean momentum,
                                            ScrollSource source, ScrollPhase phase) {
        var hits = h.runtime().lastHitTestSnapshot();
        long gen = hits == null ? 1L : hits.surfaceGeneration();
        long ver = hits == null ? 0L : hits.commitVersion();
        return new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.SCROLL,
                x, y, 0f, dx, dy, source, phase, precise, momentum,
                0, 0, 0, t, gen, ver, 0L, 0L, 1f, 0f);
    }

    /// Simulates a vertical pointer drag gesture from {@code y0} to {@code y1}.
    private static void dragVertical(HeadlessTestPlatform h, float x, float y0, float y1, int steps) {
        var hits = h.runtime().lastHitTestSnapshot();
        long gen = hits == null ? 1L : hits.surfaceGeneration();
        long ver = hits == null ? 0L : hits.commitVersion();
        long t = 0L;
        send(h, new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, PointerAction.DOWN,
                x, y0, 1f, 0f, 0f, false, 1, 1, 0, t, gen, ver));
        for (int i = 1; i <= steps; i++) {
            float y = y0 + (y1 - y0) * (i / (float) steps);
            t += 16_000_000L;
            send(h, new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, PointerAction.MOVE,
                    x, y, 1f, 0f, 0f, false, 0, 1, 0, t, gen, ver));
        }
        t += 16_000_000L;
        send(h, new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, PointerAction.UP,
                x, y1, 0f, 0f, 0f, false, 1, 0, 0, t, gen, ver));
    }

    @Test
    void enforcesFourPhaseOrderingAcrossNestedConnections() {
        var order = new ArrayList<String>();
        var outer = BoxWidget.create().size(300, 300);
        var inner = BoxWidget.create().size(300, 300);
        var controller = new ScrollController();
        var scroll = ScrollViewWidget.of(BoxWidget.create().size(300, 1200))
                .verticalController(controller);

        outer.nestedScrollConnection(new NestedScrollConnection() {
            @Override public NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
                order.add("outer:pre:" + source);
                return new NestedScrollDelta(0d, Math.min(10d, Math.max(0d, available.dy())));
            }

            @Override public NestedScrollDelta onPostScroll(NestedScrollDelta consumed, NestedScrollDelta available,
                                                            NestedScrollSource source) {
                order.add("outer:post:" + source + ":" + Math.round(consumed.dy()));
                return NestedScrollDelta.ZERO;
            }
        });
        inner.nestedScrollConnection(new NestedScrollConnection() {
            @Override public NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
                order.add("inner:pre:" + source);
                return new NestedScrollDelta(0d, Math.min(5d, Math.max(0d, available.dy())));
            }

            @Override public NestedScrollDelta onPostScroll(NestedScrollDelta consumed, NestedScrollDelta available,
                                                            NestedScrollSource source) {
                order.add("inner:post:" + source + ":" + Math.round(consumed.dy()));
                return NestedScrollDelta.ZERO;
            }
        });
        inner.child(scroll);
        outer.child(inner);

        try (var h = HeadlessTestPlatform.create(new Size(300, 300), 1f, Color.WHITE)) {
            h.mount(outer, env());
            send(h, scrollEvent(h, 150, 150, 0, 40, 0L, true, false, ScrollSource.WHEEL, ScrollPhase.NONE));
            assertEquals(List.of(
                    "outer:pre:WHEEL",
                    "inner:pre:WHEEL",
                    "inner:post:WHEEL:25",
                    "outer:post:WHEEL:25"), order);
            assertEquals(25.0, controller.offset(), 0.01);
        }
    }

    @Test
    void clampsOverConsumedAndOppositeSignDeltas() {
        var controller = new ScrollController();
        var scroll = ScrollViewWidget.of(BoxWidget.create().size(300, 1200))
                .verticalController(controller);
        var host = BoxWidget.create().size(300, 300).child(scroll);
        host.nestedScrollConnection(new NestedScrollConnection() {
            @Override public NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
                // Deliberately return over-consumption for positive and opposite-sign for negative.
                return available.dy() > 0 ? new NestedScrollDelta(0d, available.dy() * 10d)
                        : new NestedScrollDelta(0d, 50d);
            }
        });

        try (var h = HeadlessTestPlatform.create(new Size(300, 300), 1f, Color.WHITE)) {
            h.mount(host, env());
            // Positive scroll is clamped to available (+40), leaving 0 for child.
            send(h, scrollEvent(h, 150, 150, 0, 40, 0L, true, false, ScrollSource.WHEEL, ScrollPhase.NONE));
            assertEquals(0.0, controller.offset(), 0.01);

            controller.jumpTo(100.0);
            h.commit();
            // Opposite-sign return (+50 on -30) is clamped to 0, letting child scroll up by 30.
            send(h, scrollEvent(h, 150, 150, 0, -30, 16_000_000L, true, false, ScrollSource.WHEEL, ScrollPhase.NONE));
            assertEquals(70.0, controller.offset(), 0.01);
        }
    }

    @Test
    void classifiesDragTrackpadWheelAndMomentumSources() {
        var sources = new ArrayList<NestedScrollSource>();
        var postFlingCalls = new ArrayList<NestedScrollVelocity>();
        var scroll = ScrollViewWidget.of(BoxWidget.create().size(300, 1200));
        var host = BoxWidget.create().size(300, 300).child(scroll);
        host.nestedScrollConnection(new NestedScrollConnection() {
            @Override public NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
                sources.add(source);
                return NestedScrollDelta.ZERO;
            }

            @Override public NestedScrollVelocity onPostFling(NestedScrollVelocity consumed,
                                                               NestedScrollVelocity available) {
                postFlingCalls.add(available);
                return NestedScrollVelocity.ZERO;
            }
        });

        try (var h = HeadlessTestPlatform.create(new Size(300, 300), 1f, Color.WHITE)) {
            h.mount(host, env());
            // Discrete wheel.
            send(h, scrollEvent(h, 150, 150, 0, 30, 0L, false, false, ScrollSource.WHEEL, ScrollPhase.NONE));
            // Phased trackpad scroll + terminal lift.
            send(h, scrollEvent(h, 150, 150, 0, 20, 16_000_000L, true, false, ScrollSource.WHEEL, ScrollPhase.BEGAN));
            send(h, scrollEvent(h, 150, 150, 0, 0, 32_000_000L, true, false, ScrollSource.WHEEL, ScrollPhase.ENDED));
            // Momentum wheel.
            send(h, scrollEvent(h, 150, 150, 0, 15, 48_000_000L, true, true, ScrollSource.WHEEL, ScrollPhase.CHANGED));
            // Touch drag.
            dragVertical(h, 150f, 220f, 140f, 4);

            assertTrue(sources.contains(NestedScrollSource.WHEEL));
            assertTrue(sources.contains(NestedScrollSource.TRACKPAD));
            assertTrue(sources.contains(NestedScrollSource.FLING));
            assertTrue(sources.contains(NestedScrollSource.DRAG));
            assertFalse(postFlingCalls.isEmpty());
        }
    }

    @Test
    void handsResidualVelocityToOnPostFlingAndSupportsOnPreFling() {
        var preVelocities = new ArrayList<NestedScrollVelocity>();
        var postResiduals = new ArrayList<NestedScrollVelocity>();
        var controller = new ScrollController();
        var scroll = ScrollViewWidget.of(BoxWidget.create().size(300, 1200))
                .verticalController(controller);
        var host = BoxWidget.create().size(300, 300).child(scroll);
        host.nestedScrollConnection(new NestedScrollConnection() {
            @Override public NestedScrollVelocity onPreFling(NestedScrollVelocity available) {
                preVelocities.add(available);
                // Consume 25% of negative upward velocity.
                return available.vy() < 0 ? new NestedScrollVelocity(0d, available.vy() * 0.25d)
                        : NestedScrollVelocity.ZERO;
            }

            @Override public NestedScrollVelocity onPostFling(NestedScrollVelocity consumed,
                                                               NestedScrollVelocity available) {
                postResiduals.add(available);
                return NestedScrollVelocity.ZERO;
            }
        });

        try (var h = HeadlessTestPlatform.create(new Size(300, 300), 1f, Color.WHITE)) {
            h.mount(host, env());
            controller.jumpTo(40.0);
            h.commit();
            // Fast downward pointer drag (negative scroll velocity) hits offset 0 with residual velocity.
            dragVertical(h, 150f, 60f, 220f, 4);
            h.advanceTime(Duration.ofMillis(1000));
            assertFalse(preVelocities.isEmpty());
            assertTrue(preVelocities.getFirst().vy() < 0d);
            assertFalse(postResiduals.isEmpty());
            assertTrue(postResiduals.getLast().vy() < 0d);
            assertEquals(0.0, controller.offset(), 0.5);
        }
    }

    @Test
    void scrollChainingFalseStopsNestedPropagationAndLegacyChainingRemainsIntact() {
        var called = new int[1];
        var innerScroll = ScrollViewWidget.of(BoxWidget.create().size(300, 1200))
                .behavior(ScrollBehavior.DEFAULT.withScrollChaining(false));
        var host = BoxWidget.create().size(300, 300).child(innerScroll);
        host.nestedScrollConnection(new NestedScrollConnection() {
            @Override public NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
                called[0]++;
                return available;
            }
        });

        try (var h = HeadlessTestPlatform.create(new Size(300, 300), 1f, Color.WHITE)) {
            h.mount(host, env());
            send(h, scrollEvent(h, 150, 150, 0, 40, 0L, true, false, ScrollSource.WHEEL, ScrollPhase.NONE));
            assertEquals(0, called[0]);
        }

        // Legacy outer/inner ScrollView chaining without any NestedScrollConnection still works identically.
        var outerCtrl = new ScrollController();
        var innerCtrl = new ScrollController();
        var innerLegacy = ScrollViewWidget.of(BoxWidget.create().size(300, 600))
                .verticalController(innerCtrl)
                .behavior(new ScrollBehavior(ScrollPhysics.clamping(), true, true, true, true));
        var outerLegacy = ScrollViewWidget.of(BoxWidget.create().size(300, 900).child(innerLegacy))
                .verticalController(outerCtrl);
        try (var h = HeadlessTestPlatform.create(new Size(300, 300), 1f, Color.WHITE)) {
            h.mount(outerLegacy, env());
            innerCtrl.jumpTo(300.0);
            h.commit();
            dragVertical(h, 150f, 220f, 120f, 4);
            h.advanceTime(Duration.ofMillis(400));
            assertTrue(outerCtrl.offset() > 0.0);
        }
    }
}
