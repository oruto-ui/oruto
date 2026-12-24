package cloud.oruto.font.tests;

import static cloud.oruto.font.UnicodeRangeBits.*;
import static org.junit.jupiter.api.Assertions.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// OS/2 coverage is a fast negative filter before consulting cmap.
@NotNullByDefault
class UnicodeRangeBitsTest {
    /// Representative codepoints exercise block boundaries and both 64-bit words.
    @Test void scripts() {
        assertEquals(0, bitFor('Z'));
        assertEquals(1, bitFor(0x80));
        assertEquals(7, bitFor(0x03A9));
        assertEquals(9, bitFor(0x0410));
        assertEquals(11, bitFor(0x05D0));
        assertEquals(13, bitFor(0x0633));
        assertEquals(15, bitFor(0x0915));
        assertEquals(24, bitFor(0x0E01));
        assertEquals(49, bitFor(0x3042));
        assertEquals(50, bitFor(0x30A2));
        assertEquals(56, bitFor(0xAC00));
        assertEquals(59, bitFor(0x4E00));
        assertEquals(59, bitFor(0x9FFF));
        assertEquals(68, bitFor(0xFF01));
        assertEquals(71, bitFor(0x0710));
        assertEquals(91, bitFor(0xFE0F));
        assertEquals(57, bitFor(0x1F600));
        assertEquals(57, bitFor(0x20000));
        assertEquals(-1, bitFor(-1));
        assertEquals(-1, bitFor(0x110000));
    }

    /// Missing OS/2 hints do not exclude a candidate.
    @Test void filtering() {
        assertTrue(mayCover(0, 0, 0x1F600));
        assertTrue(mayCover(1, 0, 'A'));
        assertFalse(mayCover(1, 0, 0x4E00));
        assertTrue(mayCover(0, 1L << 7, 0x0710));
        assertFalse(mayCover(0, 1L << 6, 0x0710));
        assertFalse(mayCover(1, 0, 0x1F600));
        assertTrue(mayCover(1L << 57, 0, 0x1F600));
        assertTrue(mayCover(1L << 57, 0, 0x20000));
        assertTrue(mayCover(1L << 59, 0, 0x20000));
    }
}
