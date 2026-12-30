package org.glavo.oruto.core.control;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Atomic replacement and composition update. Offsets use UTF-16 code units.
@NotNullByDefault
public record TextEditTransaction(long sessionId, long baseEditRevision, long opSequence, int replaceStartUTF16,
                                  int replaceEndUTF16, String commitText, String preeditText,
                                  int newSelectionStart, int newSelectionEnd) {
    /// Rejects malformed ranges before submission.
    public TextEditTransaction {
        Objects.requireNonNull(commitText);
        Objects.requireNonNull(preeditText);
        if (opSequence < 0 || replaceStartUTF16 < 0 || replaceEndUTF16 < replaceStartUTF16
                || newSelectionStart < 0 || newSelectionEnd < newSelectionStart) {
            throw new IllegalArgumentException("Invalid text edit ranges or sequence");
        }
    }
}
