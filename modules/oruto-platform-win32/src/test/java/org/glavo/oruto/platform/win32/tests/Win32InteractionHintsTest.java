package org.glavo.oruto.platform.win32.tests;

import java.time.Duration;
import org.glavo.oruto.platform.win32.internal.Win32InteractionHints;
import org.glavo.oruto.spi.host.InteractionHints;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for pure-Java Win32 interaction hint conversions.
@NotNullByDefault
final class Win32InteractionHintsTest {
    /// Verifies Win32 timing, wheel scroll, caret blink, and DPI metric conversions.
    @Test
    void parsesWin32Values() {
        assertEquals(Duration.ofMillis(500), Win32InteractionHints.parseDoubleClickInterval(500));
        assertEquals(InteractionHints.MIN_DOUBLE_CLICK_INTERVAL, Win32InteractionHints.parseDoubleClickInterval(10));
        assertEquals(InteractionHints.DEFAULT.doubleClickInterval(), Win32InteractionHints.parseDoubleClickInterval(0));

        assertEquals(4f, Win32InteractionHints.parseMetricDp(4, 1.5f, 4f));
        assertEquals(8f, Win32InteractionHints.parseMetricDp(16, 2f, 4f));
        assertEquals(5f, Win32InteractionHints.parseMetricDp(0, 1f, 5f));

        assertEquals(Duration.ZERO, Win32InteractionHints.parseCaretBlinkInterval(-1));
        assertEquals(Duration.ZERO, Win32InteractionHints.parseCaretBlinkInterval(0));
        assertEquals(Duration.ofMillis(530), Win32InteractionHints.parseCaretBlinkInterval(530));

        assertEquals(InteractionHints.WHEEL_SCROLL_PAGE, Win32InteractionHints.parseWheelScrollLines(-1));
        assertEquals(6, Win32InteractionHints.parseWheelScrollLines(6));
        assertEquals(InteractionHints.DEFAULT.wheelScrollLines(), Win32InteractionHints.parseWheelScrollLines(0));

        assertEquals(Duration.ofMillis(250), Win32InteractionHints.parseKeyRepeatDelay(0));
        assertEquals(Duration.ofMillis(500), Win32InteractionHints.parseKeyRepeatDelay(1));
        assertEquals(Duration.ofMillis(750), Win32InteractionHints.parseKeyRepeatDelay(2));
        assertEquals(Duration.ofMillis(1000), Win32InteractionHints.parseKeyRepeatDelay(3));
        assertEquals(Duration.ofMillis(1000), Win32InteractionHints.parseKeyRepeatDelay(9));

        assertEquals(Duration.ofMillis(400), Win32InteractionHints.parseKeyRepeatInterval(0));
        assertEquals(Duration.ofMillis(33), Win32InteractionHints.parseKeyRepeatInterval(31));
        assertEquals(Duration.ofMillis(33), Win32InteractionHints.parseKeyRepeatInterval(99));
    }
}
