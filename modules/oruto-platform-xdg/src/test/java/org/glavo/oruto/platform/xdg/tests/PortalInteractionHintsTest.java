package org.glavo.oruto.platform.xdg.tests;

import java.time.Duration;
import org.glavo.oruto.platform.xdg.internal.dbus.DBusValue;
import org.glavo.oruto.platform.xdg.internal.portal.PortalInteractionHints;
import org.glavo.oruto.spi.host.InteractionHints;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for XDG Desktop Portal interaction-hint parsing and Wayland `repeat_info` conversion.
@NotNullByDefault
final class PortalInteractionHintsTest {
    /// Verifies portal mouse, keyboard, and caret blink settings update incrementally.
    @Test
    void appliesPortalSettingsAndWaylandRepeatInfo() {
        var hints = InteractionHints.DEFAULT;
        var blink = PortalInteractionHints.BlinkState.UNKNOWN;

        var step = PortalInteractionHints.applySetting(hints, blink,
                PortalInteractionHints.MOUSE_GROUP, "double-click", DBusValue.i(450));
        hints = step.hints();
        blink = step.blink();
        assertEquals(Duration.ofMillis(450), hints.doubleClickInterval());

        step = PortalInteractionHints.applySetting(hints, blink,
                PortalInteractionHints.MOUSE_GROUP, "drag-threshold", DBusValue.i(10));
        hints = step.hints();
        blink = step.blink();
        assertEquals(10f, hints.mouseDragDistanceDp());

        // Setting cycle time alone keeps caret steady until cursor-blink is explicitly enabled.
        step = PortalInteractionHints.applySetting(hints, blink,
                PortalInteractionHints.INTERFACE_GROUP, "cursor-blink-time", DBusValue.i(1200));
        hints = step.hints();
        blink = step.blink();
        assertEquals(Duration.ZERO, hints.caretBlinkInterval());

        step = PortalInteractionHints.applySetting(hints, blink,
                PortalInteractionHints.INTERFACE_GROUP, "cursor-blink", DBusValue.b(true));
        hints = step.hints();
        blink = step.blink();
        assertEquals(Duration.ofMillis(600), hints.caretBlinkInterval());

        step = PortalInteractionHints.applySetting(hints, blink,
                PortalInteractionHints.INTERFACE_GROUP, "cursor-blink", DBusValue.b(false));
        hints = step.hints();
        blink = step.blink();
        assertEquals(Duration.ZERO, hints.caretBlinkInterval());

        step = PortalInteractionHints.applySetting(hints, blink,
                PortalInteractionHints.KEYBOARD_GROUP, "delay", DBusValue.u(350));
        hints = step.hints();
        blink = step.blink();
        step = PortalInteractionHints.applySetting(hints, blink,
                PortalInteractionHints.KEYBOARD_GROUP, "repeat-interval", DBusValue.u(40));
        hints = step.hints();
        assertEquals(Duration.ofMillis(350), hints.keyRepeatDelay());
        assertEquals(Duration.ofMillis(40), hints.keyRepeatInterval());

        var repeated = PortalInteractionHints.applyWaylandRepeatInfo(hints, 25, 600);
        assertEquals(Duration.ofMillis(600), repeated.keyRepeatDelay());
        assertEquals(Duration.ofMillis(40), repeated.keyRepeatInterval());
        var unchanged = PortalInteractionHints.applyWaylandRepeatInfo(repeated, 0, 0);
        assertEquals(repeated, unchanged);
    }
}
