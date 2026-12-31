package org.glavo.oruto.core.input;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Structured keyboard shortcut declaration supporting both hardware-positional ({@link PhysicalKey})
/// and layout-dependent ({@link LogicalKey}) matching, driving dispatch, tooltip hints, menu labels,
/// and semantics.
@NotNullByDefault
public record KeyboardAccelerator(
        KeyTarget target,
        ModifierSpec modifierSpec,
        AcceleratorScope scope) {
    /// Validates required fields.
    public KeyboardAccelerator {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(modifierSpec, "modifierSpec");
        Objects.requireNonNull(scope, "scope");
    }

    /// Creates a window-scoped shortcut using the platform primary modifier (`Ctrl` or `Cmd`).
    public static KeyboardAccelerator primary(PhysicalKey key) {
        return new KeyboardAccelerator(KeyTarget.physical(key), ModifierSpec.PRIMARY, AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped layout-dependent shortcut using the platform primary modifier.
    public static KeyboardAccelerator primaryChar(char ch) {
        return character(ch, ModifierSpec.PRIMARY);
    }

    /// Creates a window-scoped layout-dependent character shortcut.
    public static KeyboardAccelerator character(char ch, ModifierSpec modifierSpec) {
        Objects.requireNonNull(modifierSpec, "modifierSpec");
        return new KeyboardAccelerator(KeyTarget.logical(LogicalKey.of(ch)), modifierSpec, AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped shortcut using `Primary+Shift`.
    public static KeyboardAccelerator primaryShift(PhysicalKey key) {
        return new KeyboardAccelerator(KeyTarget.physical(key), ModifierSpec.PRIMARY_SHIFT, AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped shortcut using `Primary+Alt`.
    public static KeyboardAccelerator primaryAlt(PhysicalKey key) {
        return new KeyboardAccelerator(KeyTarget.physical(key), ModifierSpec.PRIMARY_ALT, AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped shortcut with explicit modifier flags.
    public static KeyboardAccelerator of(PhysicalKey key, int modifiersMask) {
        return new KeyboardAccelerator(KeyTarget.physical(key),
                ModifierSpec.exact(modifiersMask, false), AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped shortcut backed by a three-state {@link ModifierSpec}.
    public static KeyboardAccelerator of(PhysicalKey key, ModifierSpec modifierSpec) {
        return new KeyboardAccelerator(KeyTarget.physical(key), modifierSpec, AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped unmodified shortcut (for function or navigation keys).
    public static KeyboardAccelerator of(PhysicalKey key) {
        return new KeyboardAccelerator(KeyTarget.physical(key), ModifierSpec.NONE, AcceleratorScope.WINDOW);
    }

    /// Returns a copy targeting {@code scope}.
    public KeyboardAccelerator withScope(AcceleratorScope scope) {
        return this.scope == scope ? this : new KeyboardAccelerator(target, modifierSpec, scope);
    }

    /// Returns a copy overriding the Shift modifier match state.
    public KeyboardAccelerator withShift(ModifierMatch match) {
        return new KeyboardAccelerator(target, modifierSpec.withShift(match), scope);
    }

    /// Returns a copy overriding the Ctrl modifier match state.
    public KeyboardAccelerator withCtrl(ModifierMatch match) {
        return new KeyboardAccelerator(target, modifierSpec.withCtrl(match), scope);
    }

    /// Returns a copy overriding the Alt modifier match state.
    public KeyboardAccelerator withAlt(ModifierMatch match) {
        return new KeyboardAccelerator(target, modifierSpec.withAlt(match), scope);
    }

    /// Returns a copy overriding the Meta modifier match state.
    public KeyboardAccelerator withMeta(ModifierMatch match) {
        return new KeyboardAccelerator(target, modifierSpec.withMeta(match), scope);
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
        return switch (target) {
            case KeyTarget.Physical p -> formatKey(p.key());
            case KeyTarget.Logical l -> switch (l.key()) {
                case LogicalKey.Character ch -> ch.character().toUpperCase(Locale.ROOT);
                case LogicalKey.Named named -> formatKey(named.key());
            };
        };
    }

    /// Returns whether this accelerator is a bare or Shift-only printable key that would collide with text entry.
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
