package org.glavo.oruto.nativeinput.tests;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.nativeinput.input.XKBKeysymDecoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises the shared logical key and text filters without loading XKB.
@NotNullByDefault
final class XkbKeysymDecoderTest {
    /// Printable Latin-1 and tagged Unicode keysyms include supplementary characters.
    @Test
    void decodesPrintableScalars() {
        assertEquals(" ", XKBKeysymDecoder.logicalKey(0x20));
        assertEquals("\u00e9", XKBKeysymDecoder.logicalKey(0xe9));
        assertEquals("\u03a9", XKBKeysymDecoder.logicalKey(0x010003a9));
        assertEquals("\ud83d\ude00", XKBKeysymDecoder.logicalKey(0x0101f600));
        for (int sym : new int[]{-1, 0, 0x0a, 0x7f, 0x9f, 0xff0d, 0x01000008, 0x0100d800, 0x0100dfff, 0x01110000}) {
            assertNull(XKBKeysymDecoder.logicalKey(sym));
        }
    }

    /// Truncation, empty input and leading control keys never produce text events.
    @Test
    void readsCompleteUTF8Text() {
        var data = MemorySegment.ofArray(new byte[4]);
        data.setString(0, "\u00e9x");
        assertEquals("\u00e9x", XKBKeysymDecoder.text(data, 3));
        assertNull(XKBKeysymDecoder.text(data, 2));
        assertNull(XKBKeysymDecoder.text(data, 4));
        assertNull(XKBKeysymDecoder.text(data, 0));
        assertNull(XKBKeysymDecoder.text(data, -1));
        data.setString(0, "\tx");
        assertNull(XKBKeysymDecoder.text(data, 2));
    }
}
