package org.glavo.oruto.core.input;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Structured keyboard shortcut declaration supporting both hardware-positional ({@link PhysicalKey})
/// and layout-dependent ({@link LogicalKey}) matching, driving dispatch, tooltip hints, menu labels,
/// and semantics.
@NotNullByDefault
public record KeyboardAccelerator(
        PhysicalKey key,
        int modifiersMask,
        boolean usePrimaryModifier,
        AcceleratorScope scope,
        ModifierSpec modifierSpec,
        KeyTarget target) {
    /// Validates required fields.
    public KeyboardAccelerator {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(modifierSpec, "modifierSpec");
        Objects.requireNonNull(target, "target");
    }

    /// Preserves exact 5-argument callers matching by {@link PhysicalKey}.
    public KeyboardAccelerator(PhysicalKey key, int modifiersMask, boolean usePrimaryModifier,
                               AcceleratorScope scope, ModifierSpec modifierSpec) {
        this(key, modifiersMask, usePrimaryModifier, scope, modifierSpec, KeyTarget.physical(key));
    }

    /// Preserves exact 4-argument callers by deriving an exact {@link ModifierSpec}.
    public KeyboardAccelerator(PhysicalKey key, int modifiersMask, boolean usePrimaryModifier, AcceleratorScope scope) {
        this(key, modifiersMask, usePrimaryModifier, scope,
                ModifierSpec.exact(modifiersMask, usePrimaryModifier), KeyTarget.physical(key));
    }

    /// Creates a window-scoped shortcut using the platform primary modifier (`Ctrl` or `Cmd`).
    public static KeyboardAccelerator primary(PhysicalKey key) {
        return new KeyboardAccelerator(key, 0, true, AcceleratorScope.WINDOW,
                ModifierSpec.PRIMARY, KeyTarget.physical(key));
    }

    /// Creates a window-scoped layout-dependent shortcut using the platform primary modifier.
    public static KeyboardAccelerator primaryChar(char ch) {
        return character(ch, ModifierSpec.PRIMARY);
    }

    /// Creates a window-scoped layout-dependent character shortcut.
    public static KeyboardAccelerator character(char ch, ModifierSpec modifierSpec) {
        Objects.requireNonNull(modifierSpec, "modifierSpec");
        var logical = LogicalKey.of(ch);
        var target = KeyTarget.logical(logical);
        PhysicalKey fallback = fallbackPhysicalKey(Character.toLowerCase(ch));
        return new KeyboardAccelerator(fallback, modifierSpec.requiredMask(0),
                modifierSpec.usePrimaryModifier(), AcceleratorScope.WINDOW, modifierSpec, target);
    }

    /// Creates a window-scoped shortcut using `Primary+Shift`.
    public static KeyboardAccelerator primaryShift(PhysicalKey key) {
        return new KeyboardAccelerator(key, KeyEvent.SHIFT, true, AcceleratorScope.WINDOW,
                ModifierSpec.PRIMARY_SHIFT, KeyTarget.physical(key));
    }

    /// Creates a window-scoped shortcut using `Primary+Alt`.
    public static KeyboardAccelerator primaryAlt(PhysicalKey key) {
        return new KeyboardAccelerator(key, KeyEvent.ALT, true, AcceleratorScope.WINDOW,
                ModifierSpec.PRIMARY_ALT, KeyTarget.physical(key));
    }

    /// Creates a window-scoped shortcut with explicit modifier flags.
    public static KeyboardAccelerator of(PhysicalKey key, int modifiersMask) {
        return new KeyboardAccelerator(key, modifiersMask, false, AcceleratorScope.WINDOW,
                ModifierSpec.exact(modifiersMask, false), KeyTarget.physical(key));
    }

    /// Creates a window-scoped shortcut backed by a three-state {@link ModifierSpec}.
    public static KeyboardAccelerator of(PhysicalKey key, ModifierSpec modifierSpec) {
        return new KeyboardAccelerator(key, modifierSpec.requiredMask(0), modifierSpec.usePrimaryModifier(),
                AcceleratorScope.WINDOW, modifierSpec, KeyTarget.physical(key));
    }

    /// Creates a window-scoped unmodified shortcut (for function or navigation keys).
    public static KeyboardAccelerator of(PhysicalKey key) {
        return new KeyboardAccelerator(key, 0, false, AcceleratorScope.WINDOW,
                ModifierSpec.NONE, KeyTarget.physical(key));
    }

    /// Returns a copy targeting {@code scope}.
    public KeyboardAccelerator withScope(AcceleratorScope scope) {
        return this.scope == scope ? this
                : new KeyboardAccelerator(key, modifiersMask, usePrimaryModifier, scope, modifierSpec, target);
    }

    /// Returns a copy overriding the Shift modifier match state.
    public KeyboardAccelerator withShift(ModifierMatch match) {
        var next = modifierSpec.withShift(match);
        return new KeyboardAccelerator(key, next.requiredMask(0), next.usePrimaryModifier(), scope, next, target);
    }

    /// Returns a copy overriding the Ctrl modifier match state.
    public KeyboardAccelerator withCtrl(ModifierMatch match) {
        var next = modifierSpec.withCtrl(match);
        return new KeyboardAccelerator(key, next.requiredMask(0), next.usePrimaryModifier(), scope, next, target);
    }

    /// Returns a copy overriding the Alt modifier match state.
    public KeyboardAccelerator withAlt(ModifierMatch match) {
        var next = modifierSpec.withAlt(match);
        return new KeyboardAccelerator(key, next.requiredMask(0), next.usePrimaryModifier(), scope, next, target);
    }

    /// Returns a copy overriding the Meta modifier match state.
    public KeyboardAccelerator withMeta(ModifierMatch match) {
        var next = modifierSpec.withMeta(match);
        return new KeyboardAccelerator(key, next.requiredMask(0), next.usePrimaryModifier(), scope, next, target);
    }

    /// Resolves the exact required modifier bitmask for a host's primary modifier.
    public int effectiveModifiers(int primaryModifierMask) {
        return modifierSpec.requiredMask(primaryModifierMask);
    }

    /// Reports whether {@code event} activates this accelerator under {@code primaryModifierMask}.
    public boolean matches(KeyEvent event, int primaryModifierMask) {
        return event.action() == KeyAction.DOWN
                && modifierSpec.matches(event.modifiersMask(), primaryModifierMask)
                && target.matches(event, modifierSpec, primaryModifierMask);
    }

    /// Formats a human-readable shortcut label (`Ctrl+Shift+S` on Windows/Linux or `⇧⌘S` on macOS).
    /// Only modifiers explicitly required to be {@link ModifierMatch#DOWN} are included.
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

    /// Formats a standardized accessibility accelerator string (`Control+Shift+S` / `Meta+Shift+S`).
    /// Only modifiers explicitly required to be {@link ModifierMatch#DOWN} are included.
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

    private String formatTarget() {
        if (target instanceof KeyTarget.Logical l && l.key() instanceof LogicalKey.Character ch) {
            return ch.character().toUpperCase(Locale.ROOT);
        }
        return formatKey(key);
    }

    /// Returns whether this accelerator is a bare or Shift-only printable key that would collide with text entry.
    public boolean isBarePrintable(int primaryModifierMask) {
        int mods = effectiveModifiers(primaryModifierMask);
        if ((mods & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META)) != 0) return false;
        if (target instanceof KeyTarget.Logical l && l.key() instanceof LogicalKey.Character) return true;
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

    private static PhysicalKey fallbackPhysicalKey(char c) {
        if (c >= 'a' && c <= 'z') return PhysicalKey.values()[c - 'a'];
        if (c >= '0' && c <= '9') return PhysicalKey.values()[PhysicalKey.DIGIT_0.ordinal() + (c - '0')];
        return switch (c) {
            case '-' -> PhysicalKey.MINUS;
            case '=', '+' -> PhysicalKey.EQUAL;
            case '[' -> PhysicalKey.BRACKET_LEFT;
            case ']' -> PhysicalKey.BRACKET_RIGHT;
            case '\\' -> PhysicalKey.BACKSLASH;
            case ';' -> PhysicalKey.SEMICOLON;
            case '\'' -> PhysicalKey.QUOTE;
            case '`' -> PhysicalKey.BACKQUOTE;
            case ',' -> PhysicalKey.COMMA;
            case '.' -> PhysicalKey.PERIOD;
            case '/', '?' -> PhysicalKey.SLASH;
            default -> PhysicalKey.UNKNOWN;
        };
    }

    /// Appends a `+`-delimited token.
    private static void appendPart(StringBuilder sb, String part) {
        if (!sb.isEmpty()) sb.append('+');
        sb.append(part);
    }

    /// Formats a {@link PhysicalKey} into a concise display label.
    public static String formatKey(PhysicalKey key) {
        String name = key.name();
        if (name.startsWith("DIGIT_")) return name.substring(6);
        if (name.startsWith("NUMPAD_") && name.length() == 8 && Character.isDigit(name.charAt(7))) {
            return "Num" + name.charAt(7);
        }
        return switch (key) {
            case ENTER -> "Enter";
            case ESCAPE -> "Esc";
            case SPACE -> "Space";
            case TAB -> "Tab";
            case BACKSPACE -> "Backspace";
            case DELETE -> "Delete";
            case INSERT -> "Insert";
            case HOME -> "Home";
            case END -> "End";
            case LEFT -> "Left";
            case RIGHT -> "Right";
            case UP -> "Up";
            case DOWN -> "Down";
            case PAGE_UP -> "PageUp";
            case PAGE_DOWN -> "PageDown";
            case BACKQUOTE -> "`";
            case MINUS -> "-";
            case EQUAL -> "=";
            case BRACKET_LEFT -> "[";
            case BRACKET_RIGHT -> "]";
            case BACKSLASH -> "\\";
            case SEMICOLON -> ";";
            case QUOTE -> "'";
            case COMMA -> ",";
            case PERIOD -> ".";
            case SLASH -> "/";
            case NUMPAD_ADD -> "Num+";
            case NUMPAD_SUBTRACT -> "Num-";
            case NUMPAD_MULTIPLY -> "Num*";
            case NUMPAD_DIVIDE -> "Num/";
            case NUMPAD_DECIMAL -> "Num.";
            case NUMPAD_COMMA -> "Num,";
            case NUMPAD_ENTER -> "NumEnter";
            case NUMPAD_EQUAL -> "Num=";
            case PRINT_SCREEN -> "PrintScreen";
            case CAPS_LOCK -> "CapsLock";
            case NUM_LOCK -> "NumLock";
            case SCROLL_LOCK -> "ScrollLock";
            case PAUSE -> "Pause";
            case CONTEXT_MENU -> "Menu";
            case HELP -> "Help";
            case MEDIA_PLAY_PAUSE -> "Play/Pause";
            case MEDIA_STOP -> "Stop";
            case MEDIA_TRACK_NEXT -> "Next";
            case MEDIA_TRACK_PREVIOUS -> "Prev";
            case AUDIO_VOLUME_UP -> "Vol+";
            case AUDIO_VOLUME_DOWN -> "Vol-";
            case AUDIO_VOLUME_MUTE -> "Mute";
            case BROWSER_BACK -> "Back";
            case BROWSER_FORWARD -> "Forward";
            case BROWSER_REFRESH -> "Refresh";
            case BROWSER_STOP -> "BrowserStop";
            case BROWSER_SEARCH -> "Search";
            case BROWSER_FAVORITES -> "Favorites";
            case BROWSER_HOME -> "BrowserHome";
            default -> name;
        };
    }
}
