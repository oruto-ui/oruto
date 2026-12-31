package org.glavo.oruto.spi.tests;

import java.time.Duration;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.InteractionHints;
import org.junit.jupiter.api.Test;
import org.jetbrains.annotations.NotNullByDefault;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link InteractionHints} validation, clamping, and immutable updates.
@NotNullByDefault
final class InteractionHintsTest {
    /// Verifies defaults, valid boundary values, and rejection of invalid domains.
    @Test
    void validationAndDefaults() {
        var d = InteractionHints.DEFAULT;
        assertEquals(Duration.ofMillis(300), d.doubleClickInterval());
        assertEquals(12f, d.mouseDoubleClickDistanceDp());
        assertEquals(24f, d.touchDoubleClickDistanceDp());
        assertEquals(5f, d.mouseDragDistanceDp());
        assertEquals(8f, d.touchDragDistanceDp());
        assertEquals(Duration.ofMillis(500), d.dragHoldDuration());
        assertEquals(Duration.ofMillis(500), d.longPressDuration());
        assertEquals(Duration.ZERO, d.caretBlinkInterval());
        assertEquals(Duration.ofMillis(420), d.keyRepeatDelay());
        assertEquals(Duration.ofMillis(65), d.keyRepeatInterval());
        assertEquals(3, d.wheelScrollLines());

        assertThrows(IllegalArgumentException.class, () -> d.withDoubleClickInterval(Duration.ofMillis(99)));
        assertThrows(IllegalArgumentException.class, () -> d.withDoubleClickInterval(Duration.ofMillis(2001)));
        assertThrows(IllegalArgumentException.class, () -> d.withMouseDoubleClickDistanceDp(-1f));
        assertThrows(IllegalArgumentException.class, () -> d.withTouchDoubleClickDistanceDp(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> d.withMouseDragDistanceDp(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> d.withTouchDragDistanceDp(-0.1f));
        assertThrows(IllegalArgumentException.class, () -> d.withDragHoldDuration(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> d.withLongPressDuration(Duration.ofMillis(-1)));
        assertThrows(IllegalArgumentException.class, () -> d.withCaretBlinkInterval(Duration.ofMillis(-1)));
        assertThrows(IllegalArgumentException.class, () -> d.withKeyRepeatDelay(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> d.withKeyRepeatInterval(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> d.withWheelScrollLines(0));
        assertThrows(IllegalArgumentException.class, () -> d.withWheelScrollLines(-2));

        var page = d.withWheelScrollLines(InteractionHints.WHEEL_SCROLL_PAGE);
        assertEquals(InteractionHints.WHEEL_SCROLL_PAGE, page.wheelScrollLines());
    }

    /// Verifies host-value clamping helpers and solid caret overrides.
    @Test
    void clampingAndCaretPolicy() {
        assertEquals(InteractionHints.MIN_DOUBLE_CLICK_INTERVAL,
                InteractionHints.clampDoubleClickInterval(Duration.ofMillis(10)));
        assertEquals(InteractionHints.MAX_DOUBLE_CLICK_INTERVAL,
                InteractionHints.clampDoubleClickInterval(Duration.ofSeconds(10)));
        assertEquals(InteractionHints.DEFAULT.doubleClickInterval(),
                InteractionHints.clampDoubleClickInterval(Duration.ZERO));
        assertEquals(6f, InteractionHints.clampDistanceDp(6f, 5f));
        assertEquals(5f, InteractionHints.clampDistanceDp(Float.NaN, 5f));
        assertEquals(5f, InteractionHints.clampDistanceDp(-2f, 5f));
        assertEquals(Duration.ofMillis(200),
                InteractionHints.clampPositiveDuration(Duration.ofMillis(200), Duration.ofMillis(500)));
        assertEquals(Duration.ofMillis(500),
                InteractionHints.clampPositiveDuration(Duration.ZERO, Duration.ofMillis(500)));
        assertEquals(Duration.ZERO, InteractionHints.clampCaretBlinkInterval(Duration.ofMillis(-50)));
        assertEquals(Duration.ofMillis(530), InteractionHints.clampCaretBlinkInterval(Duration.ofMillis(530)));
        assertEquals(InteractionHints.WHEEL_SCROLL_PAGE,
                InteractionHints.clampWheelScrollLines(InteractionHints.WHEEL_SCROLL_PAGE));
        assertEquals(3, InteractionHints.clampWheelScrollLines(0));
        assertEquals(7, InteractionHints.clampWheelScrollLines(7));

        var blinking = InteractionHints.DEFAULT.withCaretBlinkInterval(Duration.ofMillis(500));
        assertEquals(Duration.ofMillis(500), blinking.effectiveCaretBlinkInterval(false, DisplayMedium.STANDARD));
        assertEquals(Duration.ZERO, blinking.effectiveCaretBlinkInterval(true, DisplayMedium.STANDARD));
        assertEquals(Duration.ZERO, blinking.effectiveCaretBlinkInterval(false, DisplayMedium.E_PAPER));
    }

    /// Verifies `with*` methods return `this` for unchanged fields and distinct copies on mutation.
    @Test
    void immutableWithMethods() {
        var d = InteractionHints.DEFAULT;
        assertSame(d, d.withDoubleClickInterval(d.doubleClickInterval()));
        assertSame(d, d.withMouseDoubleClickDistanceDp(d.mouseDoubleClickDistanceDp()));
        assertSame(d, d.withTouchDoubleClickDistanceDp(d.touchDoubleClickDistanceDp()));
        assertSame(d, d.withMouseDragDistanceDp(d.mouseDragDistanceDp()));
        assertSame(d, d.withTouchDragDistanceDp(d.touchDragDistanceDp()));
        assertSame(d, d.withDragHoldDuration(d.dragHoldDuration()));
        assertSame(d, d.withLongPressDuration(d.longPressDuration()));
        assertSame(d, d.withCaretBlinkInterval(d.caretBlinkInterval()));
        assertSame(d, d.withKeyRepeatDelay(d.keyRepeatDelay()));
        assertSame(d, d.withKeyRepeatInterval(d.keyRepeatInterval()));
        assertSame(d, d.withWheelScrollLines(d.wheelScrollLines()));

        var updated = d.withDoubleClickInterval(Duration.ofMillis(500))
                .withMouseDragDistanceDp(10f)
                .withWheelScrollLines(6);
        assertEquals(Duration.ofMillis(300), d.doubleClickInterval());
        assertEquals(Duration.ofMillis(500), updated.doubleClickInterval());
        assertEquals(10f, updated.mouseDragDistanceDp());
        assertEquals(6, updated.wheelScrollLines());
    }
}
