package org.glavo.oruto.core.input;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Key matching target supporting either hardware-positional or layout-dependent logical matching.
@NotNullByDefault
public sealed interface KeyTarget permits KeyTarget.Physical, KeyTarget.Logical {
    /// Hardware scancode position target (invariant across keyboard layouts).
    @NotNullByDefault
    record Physical(PhysicalKey key) implements KeyTarget {
        /// Validates the key.
        public Physical {
            Objects.requireNonNull(key, "key");
        }
    }

    /// Layout-dependent logical key target (with optional non-Latin ASCII fallback).
    @NotNullByDefault
    record Logical(LogicalKey key) implements KeyTarget {
        /// Validates the key.
        public Logical {
            Objects.requireNonNull(key, "key");
        }
    }

    /// Matches a physical key position.
    static Physical physical(PhysicalKey key) {
        return new Physical(key);
    }

    /// Matches a layout-dependent logical key.
    static Logical logical(LogicalKey key) {
        return new Logical(key);
    }

    /// Evaluates whether {@code event} matches this target under {@code modifiers}.
    default boolean matches(KeyEvent event, ModifierSpec modifiers, int primaryModifierMask) {
        // Reject Ctrl+Alt shortcut matching when AltGr produced the keystroke.
        int required = modifiers.requiredMask(primaryModifierMask);
        if (event.altGraph() && (required & (KeyEvent.CTRL | KeyEvent.ALT)) == (KeyEvent.CTRL | KeyEvent.ALT)) {
            return false;
        }
        return switch (this) {
            case Physical p -> event.physicalKey() == p.key();
            case Logical l -> matchLogical(event, l.key(), modifiers, primaryModifierMask);
        };
    }

    private static boolean matchLogical(KeyEvent event, LogicalKey target,
                                        ModifierSpec modifiers, int primaryModifierMask) {
        if (target instanceof LogicalKey.Named named) {
            if (event.logicalKey() instanceof LogicalKey.Named en) return en.key() == named.key();
            return event.physicalKey() == named.key();
        }
        var ch = (LogicalKey.Character) target;
        boolean shiftDown = (event.modifiersMask() & KeyEvent.SHIFT) != 0;
        boolean anyShift = modifiers.shift() == ModifierMatch.ANY;
        var base = event.logicalKey();
        var shifted = event.shiftedLogicalKey();

        if (base != null && base.equals(ch)) {
            if (!shiftDown || anyShift || modifiers.shift() == ModifierMatch.UP) return true;
        }
        if (shifted != null && shifted.equals(ch)) {
            if (shiftDown || anyShift) return true;
        }
        // When logical key info is absent or non-Latin (e.g., Cyrillic/Greek/Arabic), fall back to physical ASCII key.
        if (base == null || isNonLatinCharacter(base)) {
            if (ch.character().length() == 1) {
                char c = ch.character().charAt(0);
                if (c >= 'a' && c <= 'z') {
                    return event.physicalKey().ordinal() == c - 'a';
                }
                if (c >= '0' && c <= '9') {
                    return event.physicalKey().ordinal() == PhysicalKey.DIGIT_0.ordinal() + (c - '0');
                }
                return matchesAsciiPunctuationFallback(event.physicalKey(), c);
            }
        }
        return false;
    }

    private static boolean isNonLatinCharacter(LogicalKey key) {
        if (!(key instanceof LogicalKey.Character c)) return false;
        if (c.character().isEmpty()) return false;
        char ch = c.character().charAt(0);
        return ch > 127 && Character.isLetter(ch);
    }

    private static boolean matchesAsciiPunctuationFallback(PhysicalKey key, char c) {
        return switch (c) {
            case '-' -> key == PhysicalKey.MINUS || key == PhysicalKey.NUMPAD_SUBTRACT;
            case '=' -> key == PhysicalKey.EQUAL || key == PhysicalKey.NUMPAD_EQUAL;
            case '+' -> key == PhysicalKey.EQUAL || key == PhysicalKey.NUMPAD_ADD;
            case '[' -> key == PhysicalKey.BRACKET_LEFT;
            case ']' -> key == PhysicalKey.BRACKET_RIGHT;
            case '\\' -> key == PhysicalKey.BACKSLASH;
            case ';' -> key == PhysicalKey.SEMICOLON;
            case '\'' -> key == PhysicalKey.QUOTE;
            case '`' -> key == PhysicalKey.BACKQUOTE;
            case ',' -> key == PhysicalKey.COMMA || key == PhysicalKey.NUMPAD_COMMA;
            case '.' -> key == PhysicalKey.PERIOD || key == PhysicalKey.NUMPAD_DECIMAL;
            case '/' -> key == PhysicalKey.SLASH || key == PhysicalKey.NUMPAD_DIVIDE;
            case '?' -> key == PhysicalKey.SLASH;
            default -> false;
        };
    }
}
