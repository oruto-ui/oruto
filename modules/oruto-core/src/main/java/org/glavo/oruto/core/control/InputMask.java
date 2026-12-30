package org.glavo.oruto.core.control;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Fixed-template input mask implementing {@link TextValidator} for dates, serial keys, IPv4, and phone numbers.
///
/// Supported tokens:
/// - `'0'`: required ASCII digit (`0-9`)
/// - `'9'`: optional ASCII digit
/// - `'A'`: required ASCII letter (`A-Z` / `a-z`)
/// - `'a'`: optional ASCII letter
/// - `'N'`: required ASCII alphanumeric
/// - `'X'`: any non-whitespace character
/// - `'\\'`: escapes the next character as a fixed literal separator
@NotNullByDefault
public final class InputMask implements TextValidator {
    /// Compiled slot describing one template position.
    private record Slot(char token, boolean literal, boolean required) {
        /// Checks whether {@code ch} satisfies this slot's character class.
        boolean accepts(char ch) {
            if (literal) return ch == token;
            return switch (token) {
                case '0', '9' -> ch >= '0' && ch <= '9';
                case 'A', 'a' -> (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z');
                case 'N' -> (ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z');
                case 'X' -> !Character.isWhitespace(ch);
                default -> ch == token;
            };
        }
    }

    /// Raw mask pattern string.
    private final String pattern;
    /// Placeholder character displayed in unfilled slots when rendering full masks.
    private final char placeholder;
    /// Compiled slot table.
    private final @Unmodifiable List<Slot> slots;

    /// Compiles {@code pattern} with placeholder {@code placeholder}.
    private InputMask(String pattern, char placeholder, List<Slot> slots) {
        this.pattern = pattern;
        this.placeholder = placeholder;
        this.slots = List.copyOf(slots);
    }

    /// Compiles a mask pattern using `'_'` as the unfilled slot placeholder.
    public static InputMask of(String pattern) {
        return of(pattern, '_');
    }

    /// Compiles a mask pattern with an explicit placeholder character.
    public static InputMask of(String pattern, char placeholder) {
        Objects.requireNonNull(pattern, "pattern");
        var slots = new ArrayList<Slot>(pattern.length());
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\\' && i + 1 < pattern.length()) {
                slots.add(new Slot(pattern.charAt(++i), true, true));
                continue;
            }
            switch (c) {
                case '0', 'A', 'N', 'X' -> slots.add(new Slot(c, false, true));
                case '9', 'a' -> slots.add(new Slot(c, false, false));
                default -> slots.add(new Slot(c, true, true));
            }
        }
        return new InputMask(pattern, placeholder, slots);
    }

    /// Returns the original mask pattern.
    public String pattern() { return pattern; }

    /// Returns the placeholder character for unfilled slots.
    public char placeholder() { return placeholder; }

    /// Formats raw input characters against the mask, automatically inserting fixed literal separators.
    public String format(String raw) {
        Objects.requireNonNull(raw, "raw");
        var out = new StringBuilder(slots.size());
        int rawIdx = 0;
        for (int i = 0; i < slots.size() && rawIdx < raw.length(); i++) {
            var slot = slots.get(i);
            if (slot.literal()) {
                out.append(slot.token());
                if (raw.charAt(rawIdx) == slot.token()) {
                    rawIdx++;
                }
                continue;
            }
            char ch = raw.charAt(rawIdx);
            if (ch == placeholder && !slot.required()) {
                rawIdx++;
                continue;
            }
            if (!slot.accepts(ch)) {
                break;
            }
            out.append(ch);
            rawIdx++;
        }
        return out.toString();
    }

    /// Extracts only user-supplied non-literal characters from masked text.
    public String stripLiterals(String masked) {
        Objects.requireNonNull(masked, "masked");
        var out = new StringBuilder(masked.length());
        int limit = Math.min(masked.length(), slots.size());
        for (int i = 0; i < limit; i++) {
            if (!slots.get(i).literal()) {
                out.append(masked.charAt(i));
            }
        }
        return out.toString();
    }

    /// Reports whether the template position {@code index} is a fixed literal separator.
    public boolean isLiteralAt(int index) {
        return index >= 0 && index < slots.size() && slots.get(index).literal();
    }

    /// Advances {@code index} past any consecutive literal separators.
    public int skipLiteralsForward(int index) {
        int i = Math.max(0, index);
        while (i < slots.size() && slots.get(i).literal()) i++;
        return i;
    }

    @Override public ValidationState validate(String candidate) {
        if (candidate.length() > slots.size()) return ValidationState.INVALID;
        for (int i = 0; i < candidate.length(); i++) {
            if (!slots.get(i).accepts(candidate.charAt(i))) {
                return ValidationState.INVALID;
            }
        }
        for (int i = candidate.length(); i < slots.size(); i++) {
            var slot = slots.get(i);
            if (!slot.literal() && slot.required()) {
                return ValidationState.INTERMEDIATE;
            }
        }
        return ValidationState.ACCEPTABLE;
    }
}
