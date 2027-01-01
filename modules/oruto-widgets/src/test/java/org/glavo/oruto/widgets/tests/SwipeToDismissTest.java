package org.glavo.oruto.widgets.tests;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.widgets.SwipeDirection;
import org.glavo.oruto.widgets.SwipeToDismiss;
import org.glavo.oruto.widgets.SwipeToDismissWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link SwipeToDismiss} thresholds, confirmation veto, RTL direction flipping,
/// {@code reset()}, custom semantic actions, and Zero Idle Cost after settling.
@NotNullByDefault
final class SwipeToDismissTest {
    private static Environment testEnv(boolean reducedMotion) {
        return DefaultWidgetSkins.apply(Theme.from(Environment.empty())).environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.REDUCED_MOTION, reducedMotion);
    }

    @Test
    void dragPastThresholdDismissesHonorsVetoAndSupportsReset() {
        var allowDismiss = new AtomicBoolean(false);
        var dismissedDir = new AtomicReference<SwipeDirection>();
        var swipe = (SwipeToDismissWidget) SwipeToDismiss.of(Box.create().size(300f, 56f))
                .startBackground(p -> Box.create())
                .endBackground(p -> Box.create())
                .dismissThreshold(0.4f)
                .confirmDismiss(_ -> allowDismiss.get())
                .onDismissed(dismissedDir::set)
                .startActionLabel("Archive")
                .endActionLabel("Delete")
                .testTag("row")
                .materialize();

        try (var h = HeadlessTestPlatform.create(new Size(300f, 80f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.FlexWidget.create(
                    org.glavo.oruto.core.widgets.FlexDirection.COLUMN).children(swipe), testEnv(true));
            assertTrue(swipe.isSettled());
            assertEquals(0, h.runtime().activeTickers());

            // Drag right past threshold while vetoed -> springs/snaps back to 0 without dismissing.
            h.drag(20f, 28f, 220f, 28f, 6, PointerKind.TOUCH);
            h.advanceTime(Duration.ofMillis(250));
            assertFalse(swipe.isDismissed());
            assertNull(dismissedDir.get());
            assertEquals(0f, swipe.dragOffset(), 1f);
            assertEquals(0, h.runtime().activeTickers());

            // Allow dismissal and drag right again -> commits START_TO_END.
            allowDismiss.set(true);
            h.drag(20f, 28f, 220f, 28f, 6, PointerKind.TOUCH);
            h.advanceTime(Duration.ofMillis(250));
            assertTrue(swipe.isDismissed());
            assertEquals(SwipeDirection.START_TO_END, dismissedDir.get());
            assertEquals(0, h.runtime().activeTickers());

            // Reset restores settled state.
            swipe.reset();
            h.commit();
            assertFalse(swipe.isDismissed());
            assertEquals(0f, swipe.dragOffset(), 0.01f);
        }
    }

    @Test
    void rtlFlipsDirectionsAndCustomSemanticActionTriggersDismiss() {
        var dismissedDir = new AtomicReference<SwipeDirection>();
        var swipe = (SwipeToDismissWidget) SwipeToDismiss.of(Box.create().size(300f, 56f).child(Text.of("Message")))
                .directions(SwipeDirection.START_TO_END)
                .onDismissed(dismissedDir::set)
                .startActionLabel("Archive")
                .testTag("item")
                .materialize();

        try (var h = HeadlessTestPlatform.create(new Size(300f, 60f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.FlexWidget.create(
                    org.glavo.oruto.core.widgets.FlexDirection.COLUMN).children(swipe),
                    testEnv(true).with(Environment.TEXT_DIRECTION, TextDirection.RTL));

            // In RTL, START_TO_END corresponds to dragging left (-X).
            h.drag(280f, 30f, 60f, 30f, 6, PointerKind.TOUCH);
            h.advanceTime(Duration.ofMillis(250));
            assertTrue(swipe.isDismissed());
            assertEquals(SwipeDirection.START_TO_END, dismissedDir.get());

            swipe.reset();
            dismissedDir.set(null);
            h.commit();

            // Custom semantic action triggers dismissal without touch gestures.
            var node = h.requireByTestTag("item");
            h.performCustomAction(node, SwipeToDismissWidget.ACTION_DISMISS_START);
            h.commit();
            assertTrue(swipe.isDismissed());
            assertEquals(SwipeDirection.START_TO_END, dismissedDir.get());
        }
    }
}
