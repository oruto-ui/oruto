package org.glavo.oruto.platform.sdl3.tests;

import org.glavo.oruto.spi.ime.IMEInputMode;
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
        assertEquals(1, event.selectionStartUTF16());
        assertEquals(4, event.selectionEndUTF16());
        assertEquals(4, Sdl3Ime.preedit(text, 3, -1).selectionStartUTF16());
        assertEquals(5, Sdl3Ime.preedit(text, -1, 0).selectionStartUTF16());
        assertEquals(5, Sdl3Ime.preedit(text, 2, Integer.MAX_VALUE).selectionEndUTF16());
    }

    /// Verifies the SDL_TextInputType enumeration.
    @Test void modes() {
        assertEquals(0, Sdl3Ime.inputType(IMEInputMode.TEXT));
        assertEquals(2, Sdl3Ime.inputType(IMEInputMode.EMAIL));
        assertEquals(4, Sdl3Ime.inputType(IMEInputMode.PASSWORD));
        assertEquals(6, Sdl3Ime.inputType(IMEInputMode.NUMERIC));
    }
}
