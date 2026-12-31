package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/// Widget captures interacting with a competing ancestor.
@NotNullByDefault
final class GestureInteropTest {
    /// Claims any move that reaches the ancestor.
    @NotNullByDefault
    private static final class Competitor implements GestureRecognizer {
        /// Whether to interrupt on the next move.
        boolean claim = true;
        /// Wins.
        int accepted;
        /// Losses.
        int rejected;
        /// Completed sequences.
        int ended;

        /// Try early acceptance to verify press protection.
        @Override public boolean acceptsSoleSurvivorOnClose() { return true; }

        /// Wait for capture classification.
        @Override public void onArenaEnter(GestureArenaEntry entry, PointerEvent down) {}

        /// Simulate crossing a drag threshold.
        @Override public void onPointerEvent(GestureArenaEntry entry, PointerEvent event) {
            if (claim && event.action() == PointerAction.MOVE) entry.resolve(GestureDisposition.ACCEPTED);
        }

        /// Count takeovers.
        @Override public void onAccepted(GestureArenaEntry entry) { accepted++; }

        /// Count protected presses.
        @Override public void onRejected(GestureArenaEntry entry) { rejected++; }

        /// Count completed takeovers.
        @Override public void onEnded(GestureArenaEntry entry) { ended++; }
    }

    /// Sends a sample with the exact pose visible to the user.
    private static void pointer(UIRuntime ui, EvaluatedPose pose, PointerAction action, float x) {
        var dispatcher = ui.inputDispatcher();
        assertTrue(dispatcher.dispatch(new PointerEvent(1, PointerKind.MOUSE, action, x, 10, 500_000_000,
                ui.surfaceGeneration(), ui.commitVersion()), pose));
        assertNull(dispatcher.activePose());
    }

    /// Captured moves disarm and rearm a button in visual space before activating it exactly once.
    @Test void transformedPress() {
        try (var host = HeadlessTestPlatform.create(new Size(320, 80), 1, Color.WHITE)) {
            var clicks = new AtomicInteger();
            var button = ActionButtonWidget.of("Send", clicks::incrementAndGet);
            button.fixedSize(80, 40);
            button.animateTransform(MotionTransformTrack.translation(CompositionSlot.allocate().id(),
                    new ScalarMotion.Tween(0, 200, 0, 1_000_000_000, new CompositionCurve.Linear(), CompositionRepeat.ONCE),
                    new ScalarMotion.Constant(0)));
            host.mount(StackWidget.create().children(button));
            var ui = host.runtime();
            var pose = EvaluatedPose.sample(Objects.requireNonNull(ui.lastScene()).compositionTracks(), 500_000_000);
            pointer(ui, pose, PointerAction.DOWN, 120);
            pointer(ui, pose, PointerAction.MOVE, 20);
            assertEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
            pointer(ui, pose, PointerAction.MOVE, 120);
            assertNotEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
            pointer(ui, pose, PointerAction.UP, 120);
            assertEquals(1, clicks.get());
        }
    }

    /// Listeners share viewport input while a translated, scaled slider edits in track coordinates.
    @Test void transformedSlider() {
        try (var host = HeadlessTestPlatform.create(new Size(320, 80), 1, Color.WHITE)) {
            var slider = SliderWidget.of(0, 100, 1, 0);
            slider.fixedSize(180, 40);
            var tx = new ScalarMotion.Tween(0, 200, 0, 1_000_000_000, new CompositionCurve.Linear(),
                    CompositionRepeat.ONCE);
            slider.animateTransform(MotionTransformTrack.translation(CompositionSlot.allocate().id(),
                    tx, new ScalarMotion.Constant(0)).withPivot(20, 0)
                    .withScale(new ScalarMotion.Constant(.5f), new ScalarMotion.Constant(1)));
            var root = StackWidget.create().children(StackWidget.offset(slider, 20, 0));
            root.onPointer(EventPhase.CAPTURING, cx -> assertEquals(cx.event().x(), cx.localX()));
            slider.onPointer(EventPhase.AT_TARGET, cx -> {
                assertEquals(2 * (cx.event().x() - 120), cx.localX(), .001f);
                assertEquals(20 + cx.localX(), cx.logicalX(), .001f);
                assertEquals(10, cx.localY());
            });
            host.mount(root);
            var ui = host.runtime();
            var pose = EvaluatedPose.sample(Objects.requireNonNull(ui.lastScene()).compositionTracks(), 500_000_000);
            pointer(ui, pose, PointerAction.DOWN, 145);
            assertEquals(25, slider.value());
            pointer(ui, pose, PointerAction.MOVE, 185);
            assertEquals(75, slider.value());
            pointer(ui, pose, PointerAction.UP, 185);
            assertNull(ui.inputDispatcher().capturedTarget(1));
        }
    }

    /// A tap activates once, while a competing move cancels the pressed button.
    @Test void actionButton() {
        try (var host = HeadlessTestPlatform.create(new Size(200, 100), 1, Color.WHITE)) {
            var competitor = new Competitor();
            var clicks = new AtomicInteger();
            var cancels = new AtomicInteger();
            var button = ActionButtonWidget.of("Send", clicks::incrementAndGet);
            button.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.CANCEL) cancels.incrementAndGet();
            });
            host.mount(StackWidget.create().children(button).addGestureRecognizer(competitor));
            host.click(10, 10);
            assertEquals(1, clicks.get());
            assertEquals(1, competitor.rejected);
            host.drag(10, 10, 22, 10, 2, PointerKind.TOUCH);
            assertEquals(1, cancels.get());
            assertEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
            assertEquals(1, clicks.get());
            assertEquals(1, competitor.accepted);
            assertEquals(1, competitor.ended);
        }
    }

    /// A cancelled tab press resets tracking. Crossing reorder slop then protects the next drag.
    @Test void reorderableTabs() {
        try (var host = HeadlessTestPlatform.create(new Size(360, 160), 1, Color.WHITE)) {
            var competitor = new Competitor();
            var destination = new AtomicInteger(-1);
            var tabs = TabsWidget.of(List.of(TabItem.of(0, "First", BoxWidget::create), TabItem.of(1, "Second", BoxWidget::create)), 0)
                    .onReorder((from, to) -> destination.set(to));
            tabs.addGestureRecognizer(competitor);
            host.mount(tabs);
            var frame = Objects.requireNonNull(host.runtime().lastHitTestSnapshot());
            var start = Objects.requireNonNull(frame.entry(tabs.bar(), tabs.bar().part(0))).worldBounds();
            var end = Objects.requireNonNull(frame.entry(tabs.bar(), tabs.bar().part(1))).worldBounds();
            host.drag(start.centerX(), start.centerY(), end.centerX() + 5, end.centerY(), 3, PointerKind.MOUSE);
            assertEquals(-1, destination.get());
            assertEquals(1, competitor.ended);
            competitor.claim = false;
            host.drag(start.centerX(), start.centerY(), end.centerX() + 5, end.centerY(), 3, PointerKind.MOUSE);
            assertEquals(1, destination.get());
            assertEquals(1, competitor.rejected);
        }
    }

    /// Slider capture rejects the competitor at press time and owns the entire adjustment.
    @Test void slider() {
        try (var host = HeadlessTestPlatform.create(new Size(200, 100), 1, Color.WHITE)) {
            var competitor = new Competitor();
            var slider = SliderWidget.of(0, 100, 1, 20);
            host.mount(StackWidget.create().children(slider).addGestureRecognizer(competitor));
            var ui = host.runtime();
            var input = ui.inputDispatcher();
            for (var action : List.of(PointerAction.DOWN, PointerAction.MOVE, PointerAction.UP)) {
                input.dispatch(new PointerEvent(1, PointerKind.TOUCH, action, action == PointerAction.DOWN ? 10 : 100,
                        10, 1, ui.surfaceGeneration(), ui.commitVersion()));
                assertEquals(1, competitor.rejected);
                assertEquals(0, competitor.accepted);
                if (action != PointerAction.UP) assertSame(slider, Objects.requireNonNull(input.capturedTarget(1)).widget());
            }
            assertNull(input.capturedTarget(1));
            assertTrue(slider.value() > 20);
        }
    }
}
