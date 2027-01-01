package org.glavo.oruto.nativeinput.input;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Decodes printable XKB key identities and text without a native library.
@NotNullByDefault
public final class XKBKeysymDecoder {
    /// Static decoder only.
    private XKBKeysymDecoder() {}

    /// Returns the printable Latin-1 or Unicode scalar encoded by a keysym, if present.
    public static @Nullable String logicalKey(int keysym) {
        int cp = (keysym >>> 24) == 1 ? keysym & 0xffffff : keysym <= 0xff ? keysym : 0;
        if (!Character.isValidCodePoint(cp) || Character.isISOControl(cp)
                || (cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE)) return null;
        return Character.toString(cp);
    }

    /// Reads a complete, NUL-terminated XKB UTF-8 result unless it begins with an ISO control.
    public static @Nullable String text(MemorySegment buffer, int byteCount) {
        if (byteCount <= 0 || byteCount >= buffer.byteSize() || buffer.get(JAVA_BYTE, byteCount) != 0) return null;
        String text = buffer.getString(0);
        return text.isEmpty() || Character.isISOControl(text.codePointAt(0)) ? null : text;
    }
}
