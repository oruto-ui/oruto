package org.glavo.oruto.core.input;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Declarative keyboard event pattern combining a physical key, transition action, and three-state modifiers.
@NotNullByDefault
public record KeyPattern(PhysicalKey key, KeyAction action, ModifierSpec modifiers) {
    /// Validates required pattern components.
    public KeyPattern {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(modifiers, "modifiers");
    }

    /// Matches an unmodified key-down event.
    public static KeyPattern down(PhysicalKey key) {
        return new KeyPattern(key, KeyAction.DOWN, ModifierSpec.NONE);
    }

    /// Matches a key-down event with {@code modifiers}.
    public static KeyPattern down(PhysicalKey key, ModifierSpec modifiers) {
        return new KeyPattern(key, KeyAction.DOWN, modifiers);
    }

    /// Matches a key-down event with the host primary modifier pressed.
    public static KeyPattern primary(PhysicalKey key) {
        return new KeyPattern(key, KeyAction.DOWN, ModifierSpec.PRIMARY);
    }

    /// Matches a key-down event with the host primary modifier and Shift pressed.
    public static KeyPattern primaryShift(PhysicalKey key) {
        return new KeyPattern(key, KeyAction.DOWN, ModifierSpec.PRIMARY_SHIFT);
    }

    /// Matches an unmodified key-up event.
    public static KeyPattern up(PhysicalKey key) {
        return new KeyPattern(key, KeyAction.UP, ModifierSpec.NONE);
    }

    /// Matches a key-up event with {@code modifiers}.
    public static KeyPattern up(PhysicalKey key, ModifierSpec modifiers) {
        return new KeyPattern(key, KeyAction.UP, modifiers);
    }

    /// Reports whether {@code event} satisfies this pattern under {@code primaryModifierMask}.
    public boolean matches(KeyEvent event, int primaryModifierMask) {
        return event.action() == action
                && event.physicalKey() == key
                && modifiers.matches(event.modifiersMask(), primaryModifierMask);
    }
}
