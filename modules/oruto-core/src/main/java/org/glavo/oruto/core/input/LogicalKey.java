package org.glavo.oruto.core.input;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Layout-dependent logical key identity independent of {@code Ctrl}/{@code Meta} control mangling.
@NotNullByDefault
public sealed interface LogicalKey permits LogicalKey.Named, LogicalKey.Character {
    /// Non-printable functional, navigation, lock, system, media, or browser key.
    @NotNullByDefault
    record Named(PhysicalKey key) implements LogicalKey {
        /// Validates the key reference.
        public Named {
            Objects.requireNonNull(key, "key");
        }
    }

    /// Case-folded layout character produced without {@code Ctrl}/{@code Meta} mangling.
    @NotNullByDefault
    record Character(String character) implements LogicalKey {
        /// Normalizes non-empty character strings to lowercase under {@link Locale#ROOT}.
        public Character {
            Objects.requireNonNull(character, "character");
            if (character.isEmpty()) throw new IllegalArgumentException("character must not be empty");
            character = character.toLowerCase(Locale.ROOT);
        }
    }

    /// Creates a character logical key from a single char.
    static Character of(char ch) {
        return new Character(String.valueOf(ch));
    }

    /// Creates a character logical key from a string.
    static Character of(String ch) {
        return new Character(ch);
    }

    /// Creates a named logical key wrapping a {@link PhysicalKey}.
    static Named named(PhysicalKey key) {
        return new Named(key);
    }
}
