package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;

/// Optional dictionary decisions at grapheme stops within complex scripts.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface ComplexLineBreakProvider {
    /// Without a dictionary any internal grapheme boundary is eligible.
    ComplexLineBreakProvider NONE = (text, offset) -> true;

    /// Returns whether a word can end at the supplied UTF-16 boundary.
    boolean canBreak(CharSequence text, int utf16Offset);
}
