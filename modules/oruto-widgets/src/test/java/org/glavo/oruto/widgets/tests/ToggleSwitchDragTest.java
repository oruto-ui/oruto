package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tests continuous dragging, threshold flipping, controlled rejection, and spring-back for {@link ToggleSwitchWidget}.
@NotNullByDefault
final class ToggleSwitchDragTest {
    /// Creates a fixed logical viewport.
    private static HeadlessTestPlatform platform() {
        return HeadlessTestPlatform.create(new Size(240, 120), 1, Color.WHITE);
    }

    /// Dispatches a primary mouse pointer event at `(x, y)` on the current generation and version.
    private static void pointer(HeadlessTestPlatform host, PointerAction action, float x, float y) {
        var ui = host.runtime();
        int buttons = (action == PointerAction.DOWN || action == PointerAction.MOVE) ? 1 : 0;
        int button = (action == PointerAction.DOWN || action == PointerAction.UP) ? 1 : 0;
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, action,
                x, y, 0, 0, 0, false, button, buttons, 0, host.nowNanos(),
                ui.surfaceGeneration(), ui.commitVersion()));
        host.commit();
    }

    /// Dragging partway from OFF (< 50%) leaves state unchanged and springs back with zero active tickers.
    @Test
    void dragPartwayOffSpringsBack() {
        try (var host = platform()) {
            var changes = new AtomicInteger();
            var toggle = ToggleSwitchWidget.of("Sync", false).onChange(ignored -> changes.incrementAndGet());
            host.mount(toggle.testTag("sw"));
            var b = host.requireByTestTag("sw").bounds();
            float startX = b.x() + 9f;
            float y = b.centerY();

            pointer(host, PointerAction.DOWN, startX, y);
            host.advanceTime(Duration.ofMillis(16));
            // Default skin travel is 14dp; 4.2dp is 30%.
            pointer(host, PointerAction.MOVE, startX + 4.2f, y);
            assertTrue(toggle.isDragging());
            assertFalse(toggle.visualChecked());
            assertEquals(0.3f, toggle.thumbPosition(), 0.02f);

            pointer(host, PointerAction.UP, startX + 4.2f, y);
            assertFalse(toggle.isDragging());
            assertFalse(toggle.checked());
            assertEquals(0, changes.get());
            assertEquals(0, host.runtime().activeTickers());

            host.advanceTime(Duration.ofMillis(40));
            float mid = toggle.thumbPosition();
            assertTrue(mid > 0f && mid < 0.3f, "Expected spring-back mid position in (0, 0.3), got " + mid);

            host.advanceTime(Duration.ofMillis(600));
            assertEquals(0f, toggle.thumbPosition(), 0.002f);
            assertEquals(0, host.runtime().activeTickers());
        }
    }

    /// Dragging partway back from ON (> 50%) keeps state checked and springs smoothly back to 1.
    @Test
    void dragPartwayOnSpringsBack() {
        try (var host = platform()) {
            var changes = new AtomicInteger();
            var toggle = ToggleSwitchWidget.of("Sync", true).onChange(ignored -> changes.incrementAndGet());
            host.mount(toggle.testTag("sw"));
            var b = host.requireByTestTag("sw").bounds();
            float startX = b.x() + 23f;
            float y = b.centerY();

            pointer(host, PointerAction.DOWN, startX, y);
            host.advanceTime(Duration.ofMillis(16));
            pointer(host, PointerAction.MOVE, startX - 4.2f, y);
            assertTrue(toggle.isDragging());
            assertTrue(toggle.visualChecked());
            assertEquals(0.7f, toggle.thumbPosition(), 0.02f);

            pointer(host, PointerAction.UP, startX - 4.2f, y);
            assertFalse(toggle.isDragging());
            assertTrue(toggle.checked());
            assertEquals(0, changes.get());
            assertEquals(0, host.runtime().activeTickers());

            host.advanceTime(Duration.ofMillis(40));
            float mid = toggle.thumbPosition();
            assertTrue(mid > 0.7f && mid < 1f, "Expected spring-back mid position in (0.7, 1), got " + mid);

            host.advanceTime(Duration.ofMillis(600));
            assertEquals(1f, toggle.thumbPosition(), 0.002f);
        }
    }

    /// Dragging past the midpoint previews visualChecked() live and commits on release in both directions.
    @Test
    void dragPastMidpointCommitsBothWays() {
        try (var host = platform()) {
            var toggle = ToggleSwitchWidget.of("Power", false);
            host.mount(toggle.testTag("sw"));
            var b = host.requireByTestTag("sw").bounds();
            float y = b.centerY();

            pointer(host, PointerAction.DOWN, b.x() + 9f, y);
            host.advanceTime(Duration.ofMillis(16));
            pointer(host, PointerAction.MOVE, b.x() + 9f + 10.5f, y);
            assertTrue(toggle.isDragging());
            assertTrue(toggle.visualChecked());
            assertFalse(toggle.checked());
            assertEquals(0.75f, toggle.thumbPosition(), 0.02f);

            pointer(host, PointerAction.UP, b.x() + 9f + 10.5f, y);
            assertTrue(toggle.checked());
            host.advanceTime(Duration.ofMillis(600));
            assertEquals(1f, toggle.thumbPosition(), 0.002f);

            pointer(host, PointerAction.DOWN, b.x() + 23f, y);
            host.advanceTime(Duration.ofMillis(16));
            pointer(host, PointerAction.MOVE, b.x() + 23f - 10.5f, y);
            assertFalse(toggle.visualChecked());
            assertTrue(toggle.checked());
            assertEquals(0.25f, toggle.thumbPosition(), 0.02f);

            pointer(host, PointerAction.UP, b.x() + 23f - 10.5f, y);
            assertFalse(toggle.checked());
            host.advanceTime(Duration.ofMillis(600));
            assertEquals(0f, toggle.thumbPosition(), 0.002f);

            // Dragging all the way to the end and releasing must not overshoot past 1.0.
            pointer(host, PointerAction.DOWN, b.x() + 9f, y);
            host.advanceTime(Duration.ofMillis(16));
            pointer(host, PointerAction.MOVE, b.x() + 9f + 20f, y);
            assertEquals(1f, toggle.thumbPosition(), 0.002f);
            pointer(host, PointerAction.UP, b.x() + 9f + 20f, y);
            assertTrue(toggle.checked());
            assertEquals(1f, toggle.thumbPosition(), 0.002f);
            host.advanceTime(Duration.ofMillis(40));
            assertEquals(1f, toggle.thumbPosition(), 0.002f);
            host.advanceTime(Duration.ofMillis(600));
            assertEquals(1f, toggle.thumbPosition(), 0.002f);
        }
    }

    /// Controlled rejection and pointer cancellation both bounce back without leaving the thumb stuck.
    @Test
    void controlledRejectionAndCancelBounceBack() {
        try (var host = platform()) {
            var source = Signal.ofBoolean(false);
            var requests = new AtomicInteger();
            var toggle = ToggleSwitchWidget.controlled("Lock", source, ignored -> requests.incrementAndGet());
            host.mount(toggle.testTag("sw"));
            var b = host.requireByTestTag("sw").bounds();
            float y = b.centerY();

            pointer(host, PointerAction.DOWN, b.x() + 9f, y);
            host.advanceTime(Duration.ofMillis(16));
            pointer(host, PointerAction.MOVE, b.x() + 9f + 11f, y);
            pointer(host, PointerAction.UP, b.x() + 9f + 11f, y);
            assertEquals(1, requests.get());
            assertFalse(toggle.checked());
            host.advanceTime(Duration.ofMillis(600));
            assertEquals(0f, toggle.thumbPosition(), 0.002f);

            pointer(host, PointerAction.DOWN, b.x() + 9f, y);
            host.advanceTime(Duration.ofMillis(16));
            pointer(host, PointerAction.MOVE, b.x() + 9f + 12f, y);
            assertTrue(toggle.isDragging());
            pointer(host, PointerAction.CANCEL, b.x() + 9f + 12f, y);
            assertFalse(toggle.isDragging());
            assertEquals(1, requests.get());
            host.advanceTime(Duration.ofMillis(600));
            assertEquals(0f, toggle.thumbPosition(), 0.002f);
        }
    }

    /// Drag axis follows RTL horizontal reversal and vertical writing mode.
    @Test
    void dragHonorsRtlAndVerticalModes() {
        try (var host = platform()) {
            var toggle = ToggleSwitchWidget.of("RTL", false);
            host.mount(toggle.testTag("sw"), Environment.empty().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            var b = host.requireByTestTag("sw").bounds();
            pointer(host, PointerAction.DOWN, b.centerX(), b.centerY());
            host.advanceTime(Duration.ofMillis(16));
            pointer(host, PointerAction.MOVE, b.centerX() - 7f, b.centerY());
            assertEquals(0.5f, toggle.thumbPosition(), 0.02f);
            pointer(host, PointerAction.UP, b.centerX() - 7f, b.centerY());
            assertTrue(toggle.checked());
        }
        try (var host = platform()) {
            var toggle = ToggleSwitchWidget.of("Vert", false);
            host.mount(toggle.testTag("sw"), Environment.empty().with(Environment.WRITING_MODE, WritingMode.VERTICAL_LR));
            var b = host.requireByTestTag("sw").bounds();
            pointer(host, PointerAction.DOWN, b.centerX(), b.centerY());
            host.advanceTime(Duration.ofMillis(16));
            pointer(host, PointerAction.MOVE, b.centerX(), b.centerY() + 7f);
            assertEquals(0.5f, toggle.thumbPosition(), 0.02f);
            pointer(host, PointerAction.UP, b.centerX(), b.centerY() + 7f);
            assertTrue(toggle.checked());
        }
    }

    /// Reduced motion snaps immediately on release, while fallback skins spring back via FrameTicker.
    @Test
    void reducedMotionSnapsAndCustomSkinSpringsViaTicker() {
        try (var host = platform()) {
            var toggle = ToggleSwitchWidget.of("Still", false);
            host.mount(toggle.testTag("sw"), Environment.empty().with(Environment.REDUCED_MOTION, true));
            var b = host.requireByTestTag("sw").bounds();
            pointer(host, PointerAction.DOWN, b.x() + 9f, b.centerY());
            pointer(host, PointerAction.MOVE, b.x() + 9f + 4.2f, b.centerY());
            pointer(host, PointerAction.UP, b.x() + 9f + 4.2f, b.centerY());
            assertEquals(0f, toggle.thumbPosition());
            assertEquals(0, host.runtime().activeTickers());
        }
        try (var host = platform()) {
            var toggle = ToggleSwitchWidget.of("Custom", false);
            var base = toggle.skin();
            toggle.skin(new ControlSkin<>() {
                @Override public LayoutMetrics measure(ToggleSwitchWidget c, LayoutContext cx, BoxConstraints limits) {
                    return base.measure(c, cx, limits);
                }
                @Override public void paint(ToggleSwitchWidget c, Canvas canvas, Rect box, float scale) {
                    base.paint(c, canvas, box, scale);
                }
            });
            host.mount(toggle.testTag("sw"));
            var b = host.requireByTestTag("sw").bounds();
            pointer(host, PointerAction.DOWN, b.x() + 9f, b.centerY());
            host.advanceTime(Duration.ofMillis(16));
            pointer(host, PointerAction.MOVE, b.x() + 9f + 5f, b.centerY());
            pointer(host, PointerAction.UP, b.x() + 9f + 5f, b.centerY());
            assertTrue(host.runtime().activeTickers() > 0);
            for (int i = 0; i < 40; i++) host.advanceTime(Duration.ofMillis(16));
            assertEquals(0f, toggle.thumbPosition(), 0.002f);
            assertEquals(0, host.runtime().activeTickers());
        }
    }

    /// Short presses under the drag threshold keep classic tap-to-toggle behavior.
    @Test
    void shortPressStillToggles() {
        try (var host = platform()) {
            var toggle = ToggleSwitchWidget.of("Tap", false);
            host.mount(toggle.testTag("sw"));
            var b = host.requireByTestTag("sw").bounds();
            pointer(host, PointerAction.DOWN, b.x() + 9f, b.centerY());
            pointer(host, PointerAction.MOVE, b.x() + 10.5f, b.centerY());
            assertFalse(toggle.isDragging());
            pointer(host, PointerAction.UP, b.x() + 10.5f, b.centerY());
            assertTrue(toggle.checked());
        }
    }
}
