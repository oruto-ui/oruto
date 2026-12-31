package org.glavo.oruto.platform.macos.tests;

import java.time.Duration;
import org.glavo.oruto.platform.macos.internal.MacOSInteractionHintsParser;
import org.glavo.oruto.spi.host.InteractionHints;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for macOS `NSEvent` / `NSUserDefaults` interaction-hint parsing.
@NotNullByDefault
final class MacOSInteractionHintsParserTest {
    /// Verifies double-click seconds, 15ms key repeat ticks, overflow saturation, and blink periods.
    @Test
    void parsesMacOSPreferences() {
        var parsed = MacOSInteractionHintsParser.parse(0.5, 25L, 2L, 0.5, 0.5);
        assertEquals(Duration.ofMillis(500), parsed.doubleClickInterval());
        assertEquals(Duration.ofMillis(375), parsed.keyRepeatDelay());
        assertEquals(Duration.ofMillis(30), parsed.keyRepeatInterval());
        assertEquals(Duration.ofMillis(500), parsed.caretBlinkInterval());

        assertEquals(InteractionHints.DEFAULT.doubleClickInterval(),
                MacOSInteractionHintsParser.parseDoubleClickInterval(Double.NaN));
        assertEquals(InteractionHints.DEFAULT.keyRepeatDelay(),
                MacOSInteractionHintsParser.parseInitialKeyRepeatTicks(0L));
        assertEquals(InteractionHints.DEFAULT.keyRepeatInterval(),
                MacOSInteractionHintsParser.parseKeyRepeatTicks(-1L));
        assertEquals(Duration.ofMillis(Long.MAX_VALUE),
                MacOSInteractionHintsParser.parseInitialKeyRepeatTicks(Long.MAX_VALUE));
        assertEquals(Duration.ZERO, MacOSInteractionHintsParser.parseCaretBlinkInterval(0.0, 0.0));
        assertEquals(Duration.ofMillis(600), MacOSInteractionHintsParser.parseCaretBlinkInterval(0.6, 0.0));
    }
}
