package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.core.input.KeyLocation;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 111A complete W3C/USB-HID {@link PhysicalKey} inventory and formatting.
@NotNullByDefault
final class PhysicalKeyCompletenessTest {
    @Test
    void everyPhysicalKeyRoundTripsThroughHIDUsageCode() {
        for (var key : PhysicalKey.values()) {
            if (key == PhysicalKey.UNKNOWN) {
                assertEquals(0, key.hidUsageCode());
                assertEquals(PhysicalKey.UNKNOWN, PhysicalKey.fromHIDUsageCode(0));
                continue;
            }
            int hid = key.hidUsageCode();
            assertNotEquals(0, hid, "Non-UNKNOWN key must have normalized HID usage code: " + key);
            assertEquals(key, PhysicalKey.fromHIDUsageCode(hid), "HID round-trip failed for " + key);
        }
    }

    @Test
    void alphanumericRangesAndCategoriesAreConsistent() {
        for (char c = 'A'; c <= 'Z'; c++) {
            assertEquals(PhysicalKey.valueOf(String.valueOf(c)), PhysicalKey.values()[c - 'A']);
        }
        for (int d = 0; d <= 9; d++) {
            assertEquals(PhysicalKey.valueOf("DIGIT_" + d),
                    PhysicalKey.values()[PhysicalKey.DIGIT_0.ordinal() + d]);
        }

        // Positional modifiers and W3C locations.
        assertEquals(KeyLocation.LEFT, PhysicalKey.SHIFT_LEFT.location());
        assertEquals(KeyLocation.RIGHT, PhysicalKey.SHIFT_RIGHT.location());
        assertEquals(KeyLocation.LEFT, PhysicalKey.CONTROL_LEFT.location());
        assertEquals(KeyLocation.RIGHT, PhysicalKey.CONTROL_RIGHT.location());
        assertEquals(KeyLocation.LEFT, PhysicalKey.ALT_LEFT.location());
        assertEquals(KeyLocation.RIGHT, PhysicalKey.ALT_RIGHT.location());
        assertEquals(KeyLocation.LEFT, PhysicalKey.META_LEFT.location());
        assertEquals(KeyLocation.RIGHT, PhysicalKey.META_RIGHT.location());
        assertEquals(KeyLocation.NUMPAD, PhysicalKey.NUMPAD_ADD.location());
        assertEquals(KeyLocation.NUMPAD, PhysicalKey.NUMPAD_ENTER.location());
        assertEquals(KeyLocation.STANDARD, PhysicalKey.F13.location());

        // Extended function keys F13-F24.
        for (int f = 1; f <= 24; f++) {
            assertTrue(PhysicalKey.valueOf("F" + f).isFunctionKey());
        }

        // Media & browser categories.
        assertTrue(PhysicalKey.MEDIA_PLAY_PAUSE.isMediaKey());
        assertTrue(PhysicalKey.AUDIO_VOLUME_UP.isMediaKey());
        assertTrue(PhysicalKey.BROWSER_BACK.isBrowserKey());
        assertTrue(PhysicalKey.NUMPAD_0.isNumpad());
        assertTrue(PhysicalKey.NUMPAD_EQUAL.isNumpad());

        // Display labels and bare printable checks.
        assertEquals("F13", KeyboardAccelerator.formatKey(PhysicalKey.F13));
        assertEquals("Num+", KeyboardAccelerator.formatKey(PhysicalKey.NUMPAD_ADD));
        assertEquals("/", KeyboardAccelerator.formatKey(PhysicalKey.SLASH));
        assertTrue(KeyboardAccelerator.of(PhysicalKey.SLASH).isBarePrintable(0));
        assertTrue(KeyboardAccelerator.of(PhysicalKey.NUMPAD_ADD).isBarePrintable(0));
        assertFalse(KeyboardAccelerator.of(PhysicalKey.F13).isBarePrintable(0));
    }
}
