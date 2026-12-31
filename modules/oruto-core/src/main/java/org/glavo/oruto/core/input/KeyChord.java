package org.glavo.oruto.core.input;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable single step in a {@link KeyboardAccelerator} sequence, combining a {@link KeyTarget}
/// with a three-state {@link ModifierSpec}.
@NotNullByDefault
public record KeyChord(
        KeyTarget target,
        ModifierSpec modifierSpec) {
    /// Validates required fields.
    public KeyChord {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(modifierSpec, "modifierSpec");
    }

    /// Creates a chord using the platform primary modifier (`Ctrl` or `Cmd`).
    public static KeyChord primary(PhysicalKey key) {
        return new KeyChord(KeyTarget.physical(key), ModifierSpec.PRIMARY);
    }

    /// Creates a layout-dependent chord using the platform primary modifier.
    public static KeyChord primaryChar(char ch) {
        return character(ch, ModifierSpec.PRIMARY);
    }

    /// Creates a layout-dependent character chord with explicit modifiers.
    public static KeyChord character(char ch, ModifierSpec modifierSpec) {
        Objects.requireNonNull(modifierSpec, "modifierSpec");
        return new KeyChord(KeyTarget.logical(LogicalKey.of(ch)), modifierSpec);
    }

    /// Creates a chord using `Primary+Shift`.
    public static KeyChord primaryShift(PhysicalKey key) {
        return new KeyChord(KeyTarget.physical(key), ModifierSpec.PRIMARY_SHIFT);
    }

    /// Creates a chord using `Primary+Alt`.
    public static KeyChord primaryAlt(PhysicalKey key) {
        return new KeyChord(KeyTarget.physical(key), ModifierSpec.PRIMARY_ALT);
    }

    /// Creates an unmodified physical key chord.
    public static KeyChord of(PhysicalKey key) {
        return new KeyChord(KeyTarget.physical(key), ModifierSpec.NONE);
    }

    /// Creates a physical key chord with exact required modifier bits.
    public static KeyChord of(PhysicalKey key, int modifiersMask) {
        return new KeyChord(KeyTarget.physical(key), ModifierSpec.exact(modifiersMask, false));
    }

    /// Creates a physical key chord backed by a three-state {@link ModifierSpec}.
    public static KeyChord of(PhysicalKey key, ModifierSpec modifierSpec) {
        return new KeyChord(KeyTarget.physical(key), modifierSpec);
    }

    /// Returns a copy overriding the Shift match state.
    public KeyChord withShift(ModifierMatch match) {
        return new KeyChord(target, modifierSpec.withShift(match));
    }

    /// Returns a copy overriding the Ctrl match state.
    public KeyChord withCtrl(ModifierMatch match) {
        return new KeyChord(target, modifierSpec.withCtrl(match));
    }

    /// Returns a copy overriding the Alt match state.
    public KeyChord withAlt(ModifierMatch match) {
        return new KeyChord(target, modifierSpec.withAlt(match));
    }

    /// Returns a copy overriding the Meta match state.
    public KeyChord withMeta(ModifierMatch match) {
        return new KeyChord(target, modifierSpec.withMeta(match));
    }

    /// Resolves the required modifier bitmask for the supplied primary modifier.
    public int effectiveModifiers(int primaryModifierMask) {
        return modifierSpec.requiredMask(primaryModifierMask);
    }

    /// Reports whether {@code event} matches this single step under {@code primaryModifierMask}.
    public boolean matches(KeyEvent event, int primaryModifierMask) {
        return event.action() == KeyAction.DOWN
                && modifierSpec.matches(event.modifiersMask(), primaryModifierMask)
                && target.matches(event, modifierSpec, primaryModifierMask);
    }

    /// Returns whether this chord is a bare or Shift-only printable key that would collide with text entry.
    public boolean isBarePrintable(int primaryModifierMask) {
        int mods = effectiveModifiers(primaryModifierMask);
        if ((mods & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META)) != 0) return false;
        return switch (target) {
            case KeyTarget.Physical p -> isBarePrintablePhysical(p.key());
            case KeyTarget.Logical l -> switch (l.key()) {
                case LogicalKey.Character ignored -> true;
                case LogicalKey.Named named -> isBarePrintablePhysical(named.key());
            };
        };
    }

    /// Formats a human-readable single-chord label (`Ctrl+Shift+S` or `⇧⌘S`).
    public String formatDisplay(int primaryModifierMask, boolean macSymbols) {
        int mods = effectiveModifiers(primaryModifierMask);
        var sb = new StringBuilder();
        String keyLabel = formatTarget();
        if (macSymbols) {
            if ((mods & KeyEvent.CTRL) != 0) sb.append('⌃');
            if ((mods & KeyEvent.ALT) != 0) sb.append('⌥');
            if ((mods & KeyEvent.SHIFT) != 0) sb.append('⇧');
            if ((mods & KeyEvent.META) != 0) sb.append('⌘');
            sb.append(keyLabel);
            return sb.toString();
        }
        if ((mods & KeyEvent.CTRL) != 0) appendPart(sb, "Ctrl");
        if ((mods & KeyEvent.ALT) != 0) appendPart(sb, "Alt");
        if ((mods & KeyEvent.SHIFT) != 0) appendPart(sb, "Shift");
        if ((mods & KeyEvent.META) != 0) appendPart(sb, "Meta");
        appendPart(sb, keyLabel);
        return sb.toString();
    }

    /// Formats a standardized accessibility label (`Control+Shift+S` / `Meta+Shift+S`).
    public String formatA11y(int primaryModifierMask) {
        int mods = effectiveModifiers(primaryModifierMask);
        var sb = new StringBuilder();
        if ((mods & KeyEvent.CTRL) != 0) appendPart(sb, "Control");
        if ((mods & KeyEvent.ALT) != 0) appendPart(sb, "Alt");
        if ((mods & KeyEvent.SHIFT) != 0) appendPart(sb, "Shift");
        if ((mods & KeyEvent.META) != 0) appendPart(sb, "Meta");
        appendPart(sb, formatTarget());
        return sb.toString();
    }

    /// Formats the key target without modifier prefixes.
    private String formatTarget() {
        return switch (target) {
            case KeyTarget.Physical p -> KeyboardAccelerator.formatKey(p.key());
            case KeyTarget.Logical l -> switch (l.key()) {
                case LogicalKey.Character ch -> ch.character().toUpperCase(Locale.ROOT);
                case LogicalKey.Named named -> KeyboardAccelerator.formatKey(named.key());
            };
        };
    }

    /// Reports whether a physical key emits printable characters when unmodified or shifted.
    private static boolean isBarePrintablePhysical(PhysicalKey key) {
        String name = key.name();
        if (name.length() == 1 || name.startsWith("DIGIT_") || key == PhysicalKey.SPACE) return true;
        return switch (key) {
            case BACKQUOTE, MINUS, EQUAL, BRACKET_LEFT, BRACKET_RIGHT, BACKSLASH,
                    SEMICOLON, QUOTE, COMMA, PERIOD, SLASH, INTL_BACKSLASH, INTL_RO, INTL_YEN,
                    NUMPAD_0, NUMPAD_1, NUMPAD_2, NUMPAD_3, NUMPAD_4, NUMPAD_5, NUMPAD_6, NUMPAD_7,
                    NUMPAD_8, NUMPAD_9, NUMPAD_DECIMAL, NUMPAD_COMMA, NUMPAD_ADD, NUMPAD_SUBTRACT,
                    NUMPAD_MULTIPLY, NUMPAD_DIVIDE, NUMPAD_EQUAL -> true;
            default -> false;
        };
    }

    /// Appends a `+`-delimited token.
    private static void appendPart(StringBuilder sb, String part) {
        if (!sb.isEmpty()) sb.append('+');
        sb.append(part);
    }
}
