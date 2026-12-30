package org.glavo.oruto.widgets.osk;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable output returned by an {@link OSKInputMethodEngine} after handling one key event.
@NotNullByDefault
public record OSKInputState(
        String preedit,
        @Unmodifiable List<String> candidates,
        @Nullable String committedText
) {
    /// Empty composition state with no candidates or committed text.
    public static final OSKInputState EMPTY = new OSKInputState("", List.of(), null);

    /// Validates non-null preedit and snapshots candidates.
    public OSKInputState {
        Objects.requireNonNull(preedit);
        candidates = List.copyOf(candidates);
    }

    /// Creates a state that immediately commits text with no pending preedit or candidates.
    public static OSKInputState commit(String text) {
        return new OSKInputState("", List.of(), Objects.requireNonNull(text));
    }
}
