package org.glavo.oruto.core.input;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Structured keyboard shortcut declaration driving dispatch, tooltip hints, menu labels, and semantics.
@NotNullByDefault
public record KeyboardAccelerator(
        PhysicalKey key,
        int modifiersMask,
        boolean usePrimaryModifier,
        AcceleratorScope scope,
        ModifierSpec modifierSpec) {
    /// Validates required fields.
    public KeyboardAccelerator {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(modifierSpec, "modifierSpec");
    }

    /// Preserves exact 4-argument callers by deriving an exact {@link ModifierSpec}.
    public KeyboardAccelerator(PhysicalKey key, int modifiersMask, boolean usePrimaryModifier, AcceleratorScope scope) {
        this(key, modifiersMask, usePrimaryModifier, scope, ModifierSpec.exact(modifiersMask, usePrimaryModifier));
    }

    /// Creates a window-scoped shortcut using the platform primary modifier (`Ctrl` or `Cmd`).
    public static KeyboardAccelerator primary(PhysicalKey key) {
        return new KeyboardAccelerator(key, 0, true, AcceleratorScope.WINDOW, ModifierSpec.PRIMARY);
    }

    /// Creates a window-scoped shortcut using `Primary+Shift`.
    public static KeyboardAccelerator primaryShift(PhysicalKey key) {
        return new KeyboardAccelerator(key, KeyEvent.SHIFT, true, AcceleratorScope.WINDOW, ModifierSpec.PRIMARY_SHIFT);
    }

    /// Creates a window-scoped shortcut using `Primary+Alt`.
    public static KeyboardAccelerator primaryAlt(PhysicalKey key) {
        return new KeyboardAccelerator(key, KeyEvent.ALT, true, AcceleratorScope.WINDOW, ModifierSpec.PRIMARY_ALT);
    }

    /// Creates a window-scoped shortcut with explicit modifier flags.
    public static KeyboardAccelerator of(PhysicalKey key, int modifiersMask) {
        return new KeyboardAccelerator(key, modifiersMask, false, AcceleratorScope.WINDOW,
                ModifierSpec.exact(modifiersMask, false));
    }

    /// Creates a window-scoped shortcut backed by a three-state {@link ModifierSpec}.
    public static KeyboardAccelerator of(PhysicalKey key, ModifierSpec modifierSpec) {
        return new KeyboardAccelerator(key, modifierSpec.requiredMask(0), modifierSpec.usePrimaryModifier(),
                AcceleratorScope.WINDOW, modifierSpec);
    }

    /// Creates a window-scoped unmodified shortcut (for function or navigation keys).
    public static KeyboardAccelerator of(PhysicalKey key) {
        return new KeyboardAccelerator(key, 0, false, AcceleratorScope.WINDOW, ModifierSpec.NONE);
    }

    /// Returns a copy targeting {@code scope}.
    public KeyboardAccelerator withScope(AcceleratorScope scope) {
        return this.scope == scope ? this
                : new KeyboardAccelerator(key, modifiersMask, usePrimaryModifier, scope, modifierSpec);
    }

    /// Returns a copy overriding the Shift modifier match state.
    public KeyboardAccelerator withShift(ModifierMatch match) {
        var next = modifierSpec.withShift(match);
        return new KeyboardAccelerator(key, next.requiredMask(0), next.usePrimaryModifier(), scope, next);
    }

    /// Returns a copy overriding the Ctrl modifier match state.
    public KeyboardAccelerator withCtrl(ModifierMatch match) {
        var next = modifierSpec.withCtrl(match);
        return new KeyboardAccelerator(key, next.requiredMask(0), next.usePrimaryModifier(), scope, next);
    }

    /// Returns a copy overriding the Alt modifier match state.
    public KeyboardAccelerator withAlt(ModifierMatch match) {
        var next = modifierSpec.withAlt(match);
        return new KeyboardAccelerator(key, next.requiredMask(0), next.usePrimaryModifier(), scope, next);
    }

    /// Returns a copy overriding the Meta modifier match state.
    public KeyboardAccelerator withMeta(ModifierMatch match) {
        var next = modifierSpec.withMeta(match);
        return new KeyboardAccelerator(key, next.requiredMask(0), next.usePrimaryModifier(), scope, next);
    }

    /// Resolves the exact required modifier bitmask for a host's primary modifier.
    public int effectiveModifiers(int primaryModifierMask) {
        return modifierSpec.requiredMask(primaryModifierMask);
    }

    /// Reports whether {@code event} activates this accelerator under {@code primaryModifierMask}.
    public boolean matches(KeyEvent event, int primaryModifierMask) {
        return event.action() == KeyAction.DOWN
                && event.physicalKey() == key
                && modifierSpec.matches(event.modifiersMask(), primaryModifierMask);
    }

    /// Formats a human-readable shortcut label (`Ctrl+Shift+S` on Windows/Linux or `⇧⌘S` on macOS).
    /// Only modifiers explicitly required to be {@link ModifierMatch#DOWN} are included.
    public String formatDisplay(int primaryModifierMask, boolean macSymbols) {
        int mods = effectiveModifiers(primaryModifierMask);
        var sb = new StringBuilder();
        if (macSymbols) {
            if ((mods & KeyEvent.CTRL) != 0) sb.append('⌃');
            if ((mods & KeyEvent.ALT) != 0) sb.append('⌥');
            if ((mods & KeyEvent.SHIFT) != 0) sb.append('⇧');
            if ((mods & KeyEvent.META) != 0) sb.append('⌘');
            sb.append(formatKey(key));
            return sb.toString();
        }
        if ((mods & KeyEvent.CTRL) != 0) appendPart(sb, "Ctrl");
        if ((mods & KeyEvent.ALT) != 0) appendPart(sb, "Alt");
        if ((mods & KeyEvent.SHIFT) != 0) appendPart(sb, "Shift");
        if ((mods & KeyEvent.META) != 0) appendPart(sb, "Meta");
        appendPart(sb, formatKey(key));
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
        appendPart(sb, formatKey(key));
        return sb.toString();
    }

    /// Returns whether this accelerator is a bare or Shift-only printable key that would collide with text entry.
    public boolean isBarePrintable(int primaryModifierMask) {
        int mods = effectiveModifiers(primaryModifierMask);
        if ((mods & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META)) != 0) return false;
        String name = key.name();
        return name.length() == 1 || name.startsWith("DIGIT_") || key == PhysicalKey.SPACE;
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
            default -> name;
        };
    }
}
