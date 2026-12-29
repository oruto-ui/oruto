package org.glavo.oruto.platform.sdl3.tests;

import org.glavo.oruto.spi.ime.ImeInputMode;
import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Checks conversion independently of an installed input method.
@NotNullByDefault
class Sdl3ImeAndTextTest {
    /// SDL character indices count a supplementary character once.
    @Test void offsets() {
        var text = "a\u4e2d\ud83d\ude03z";
        var event = Sdl3Ime.preedit(text, 1, 2);
        assertEquals(1, event.selectionStartUtf16());
        assertEquals(4, event.selectionEndUtf16());
        assertEquals(4, Sdl3Ime.preedit(text, 3, -1).selectionStartUtf16());
        assertEquals(5, Sdl3Ime.preedit(text, -1, 0).selectionStartUtf16());
        assertEquals(5, Sdl3Ime.preedit(text, 2, Integer.MAX_VALUE).selectionEndUtf16());
    }

    /// Verifies the SDL_TextInputType enumeration.
    @Test void modes() {
        assertEquals(0, Sdl3Ime.inputType(ImeInputMode.TEXT));
        assertEquals(2, Sdl3Ime.inputType(ImeInputMode.EMAIL));
        assertEquals(4, Sdl3Ime.inputType(ImeInputMode.PASSWORD));
        assertEquals(6, Sdl3Ime.inputType(ImeInputMode.NUMERIC));
    }
}
