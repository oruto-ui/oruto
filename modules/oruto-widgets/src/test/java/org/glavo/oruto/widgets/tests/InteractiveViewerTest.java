package org.glavo.oruto.widgets.tests;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.widgets.InteractiveViewer;
import org.glavo.oruto.widgets.InteractiveViewerController;
import org.glavo.oruto.widgets.InteractiveViewerWidget;
import org.glavo.oruto.widgets.WheelZoomMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link InteractiveViewer} focal-point zoom math, boundary clamping, keyboard/wheel controls,
/// inverse hit-testing of child buttons under zoom+pan transforms, and Zero Idle Cost.
@NotNullByDefault
final class InteractiveViewerTest {
    private static Environment testEnv() {
        return DefaultWidgetSkins.apply(Theme.from(Environment.empty())).environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.REDUCED_MOTION, true);
    }

    @Test
    void focalZoomClampingKeyboardAndResetMaintainZeroIdleCost() {
        var controller = new InteractiveViewerController();
        var viewer = (InteractiveViewerWidget) InteractiveViewer.of(Box.create().size(200f, 200f))
                .controller(controller)
                .minScale(0.5f)
                .maxScale(4.0f)
                .boundaryMargin(Insets.ZERO)
                .wheelZoomMode(WheelZoomMode.CTRL_WHEEL)
                .materialize();

        try (var h = HeadlessTestPlatform.create(new Size(200f, 200f), 1f, Color.WHITE)) {
            h.mount(viewer, testEnv());
            assertEquals(0, h.runtime().activeTickers());
            assertEquals(1f, controller.peekScale(), 0.001f);

            // Focal point (100, 100) stays fixed in content space when zooming to 2.0x.
            float focalX = 100f, focalY = 100f;
            float contentBeforeX = (focalX - controller.peekTranslationX()) / controller.peekScale();
            float contentBeforeY = (focalY - controller.peekTranslationY()) / controller.peekScale();
            controller.zoomTo(2f, focalX, focalY, false);
            h.commit();
            assertEquals(2f, controller.peekScale(), 0.001f);
            float contentAfterX = (focalX - controller.peekTranslationX()) / controller.peekScale();
            float contentAfterY = (focalY - controller.peekTranslationY()) / controller.peekScale();
            assertEquals(contentBeforeX, contentAfterX, 0.01f);
            assertEquals(contentBeforeY, contentAfterY, 0.01f);

            // Boundary clamping prevents panning past [vw - scaledW, 0] = [-200, 0].
            controller.panBy(500f, 500f);
            assertEquals(0f, controller.peekTranslationX(), 0.01f);
            assertEquals(0f, controller.peekTranslationY(), 0.01f);
            controller.panBy(-500f, -500f);
            assertEquals(-200f, controller.peekTranslationX(), 0.01f);
            assertEquals(-200f, controller.peekTranslationY(), 0.01f);

            // Reset returns to identity with zero tickers.
            controller.reset(false);
            h.commit();
            assertEquals(1f, controller.peekScale(), 0.001f);
            assertEquals(0f, controller.peekTranslationX(), 0.001f);
            assertEquals(0f, controller.peekTranslationY(), 0.001f);
            assertEquals(0, h.runtime().activeTickers());

            // Ctrl+wheel zooms in around pointer focal point.
            var snap = Objects.requireNonNull(h.runtime().lastHitTestSnapshot());
            var wheel = new PointerEvent(1, PointerKind.MOUSE, org.glavo.oruto.core.input.StylusTool.NONE,
                    PointerAction.SCROLL, 120f, 80f, 0f, 0f, -1f, false, 0, 0, KeyEvent.CTRL, h.nowNanos(),
                    snap.surfaceGeneration(), snap.commitVersion());
            h.runtime().inputDispatcher().dispatch(wheel);
            h.commit();
            assertTrue(controller.peekScale() > 1f);

            // Keyboard '0' resets, '+' zooms in, arrows pan.
            h.runtime().focusManager().requestFocus(new FocusTarget(viewer), FocusOrigin.KEYBOARD);
            h.pressKey(PhysicalKey.DIGIT_0, 0, "0");
            h.commit();
            assertEquals(1f, controller.peekScale(), 0.001f);
            h.pressKey(PhysicalKey.EQUAL, 0, "=");
            h.commit();
            assertTrue(controller.peekScale() > 1.1f);
            h.pressKey(PhysicalKey.RIGHT, 0, null);
            h.commit();
            assertTrue(controller.peekTranslationX() < 0f);
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    @Test
    void childButtonRemainsAccuratelyHitTestableWhenZoomedAndPanned() {
        var clicks = new AtomicInteger();
        var controller = new InteractiveViewerController();
        var viewer = (InteractiveViewerWidget) InteractiveViewer.of(
                        Flex.row(Box.create().size(60f, 40f), ActionButton.of("Target", clicks::incrementAndGet).testTag("target")))
                .controller(controller)
                .materialize();
        var button = viewer.content().children().get(1);

        try (var h = HeadlessTestPlatform.create(new Size(240f, 160f), 1f, Color.WHITE)) {
            h.mount(viewer, testEnv());
            Rect base = Objects.requireNonNull(button.layoutGeometry()).logicalBounds();

            // Zoom to 2.0x at origin and pan by (-40, -30).
            controller.zoomTo(2f, 0f, 0f, false);
            controller.panBy(-40f, -30f);
            h.commit();

            float screenX = base.centerX() * 2f - 40f;
            float screenY = base.centerY() * 2f - 30f;
            assertTrue(screenX > 0f && screenX < 240f && screenY > 0f && screenY < 160f,
                    "Transformed button center should remain visible: (" + screenX + ", " + screenY + ")");
            h.click(screenX, screenY);
            assertEquals(1, clicks.get(), "Click at transformed screen coordinates must fire child button");

            // Click outside the clipped viewport must NOT fire the button.
            h.click(260f, 10f);
            assertEquals(1, clicks.get());
        }
    }
}
