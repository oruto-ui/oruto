package org.glavo.oruto.platform.sdl3.tests;

import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// Checks conversion independently of an installed input method.
@NotNullByDefault
class SDL3IMEAndTextTest {
    /// SDL character indices count a supplementary character once.
    @Test void offsets() {
        var text = "a\u4e2d\ud83d\ude03z";
        var event = SDL3IME.preedit(text, 1, 2);
        assertEquals(1, event.selectionStartUTF16());
        assertEquals(4, event.selectionEndUTF16());
        assertEquals(4, SDL3IME.preedit(text, 3, -1).selectionStartUTF16());
        assertEquals(5, SDL3IME.preedit(text, -1, 0).selectionStartUTF16());
        assertEquals(5, SDL3IME.preedit(text, 2, Integer.MAX_VALUE).selectionEndUTF16());
    }

    /// Verifies the SDL_TextInputType enumeration.
    @Test void modes() {
        assertEquals(0, SDL3IME.inputType(IMEInputMode.TEXT));
        assertEquals(2, SDL3IME.inputType(IMEInputMode.EMAIL));
        assertEquals(4, SDL3IME.inputType(IMEInputMode.PASSWORD));
        assertEquals(6, SDL3IME.inputType(IMEInputMode.NUMERIC));
    }
}
