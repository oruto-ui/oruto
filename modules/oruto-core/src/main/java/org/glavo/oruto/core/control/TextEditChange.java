package org.glavo.oruto.core.control;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable description of a single committed text edit proposed against a {@link TextInput}.
///
/// @param oldText           committed document text before the edit
/// @param replaceStartUTF16 inclusive starting UTF-16 offset in {@code oldText}
/// @param replaceEndUTF16   exclusive ending UTF-16 offset in {@code oldText}
/// @param insertedText      replacement text inserted over {@code [replaceStartUTF16, replaceEndUTF16)}
/// @param newSelectionStart inclusive selection start in {@link #newText()}
/// @param newSelectionEnd   exclusive selection end in {@link #newText()}
@NotNullByDefault
public record TextEditChange(
        String oldText,
        int replaceStartUTF16,
        int replaceEndUTF16,
        String insertedText,
        int newSelectionStart,
        int newSelectionEnd
) {
    /// Validates UTF-16 replacement and post-edit selection bounds.
    public TextEditChange {
        Objects.requireNonNull(oldText, "oldText");
        Objects.requireNonNull(insertedText, "insertedText");
        if (replaceStartUTF16 < 0 || replaceEndUTF16 < replaceStartUTF16 || replaceEndUTF16 > oldText.length()) {
            throw new IllegalArgumentException(
                    "Invalid replacement range [" + replaceStartUTF16 + ", " + replaceEndUTF16 + ") for length " + oldText.length());
        }
        int newLen = oldText.length() - (replaceEndUTF16 - replaceStartUTF16) + insertedText.length();
        if (newSelectionStart < 0 || newSelectionEnd < newSelectionStart || newSelectionEnd > newLen) {
            throw new IllegalArgumentException(
                    "Invalid post-edit selection [" + newSelectionStart + ", " + newSelectionEnd + ") for length " + newLen);
        }
    }

    /// Computes the resulting committed document text after applying this edit.
    public String newText() {
        return oldText.substring(0, replaceStartUTF16) + insertedText + oldText.substring(replaceEndUTF16);
    }

    /// Returns a copy replacing {@code insertedText} and collapsing the caret to the end of the replacement.
    public TextEditChange withInsertedText(String replacement) {
        Objects.requireNonNull(replacement, "replacement");
        int caret = replaceStartUTF16 + replacement.length();
        return new TextEditChange(oldText, replaceStartUTF16, replaceEndUTF16, replacement, caret, caret);
    }

    /// Returns a copy updating the replacement range and text, collapsing the caret to the end.
    public TextEditChange withReplacement(int startUTF16, int endUTF16, String replacement) {
        Objects.requireNonNull(replacement, "replacement");
        int caret = startUTF16 + replacement.length();
        return new TextEditChange(oldText, startUTF16, endUTF16, replacement, caret, caret);
    }

    /// Returns a copy updating only the post-edit selection offsets.
    public TextEditChange withSelection(int selectionStart, int selectionEnd) {
        return new TextEditChange(oldText, replaceStartUTF16, replaceEndUTF16, insertedText, selectionStart, selectionEnd);
    }

    /// Returns whether applying this change leaves the document text unchanged.
    public boolean isNoOp() {
        return replaceStartUTF16 == replaceEndUTF16 && insertedText.isEmpty();
    }
}
