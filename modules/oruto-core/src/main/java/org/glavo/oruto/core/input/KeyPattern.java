package org.glavo.oruto.core.input;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Declarative keyboard event pattern combining a physical or logical {@link KeyTarget},
/// transition action, and three-state modifiers.
@NotNullByDefault
public record KeyPattern(KeyTarget target, KeyAction action, ModifierSpec modifiers) {
    /// Validates required pattern components.
    public KeyPattern {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(modifiers, "modifiers");
    }

    /// Matches a physical key transition with {@code modifiers}.
    public static KeyPattern of(PhysicalKey key, KeyAction action, ModifierSpec modifiers) {
        return new KeyPattern(KeyTarget.physical(key), action, modifiers);
    }

    /// Matches an unmodified physical key-down event.
    public static KeyPattern down(PhysicalKey key) {
        return new KeyPattern(KeyTarget.physical(key), KeyAction.DOWN, ModifierSpec.NONE);
    }

    /// Matches a physical key-down event with {@code modifiers}.
    public static KeyPattern down(PhysicalKey key, ModifierSpec modifiers) {
        return new KeyPattern(KeyTarget.physical(key), KeyAction.DOWN, modifiers);
    }

    /// Matches a layout-dependent character key-down event with {@code modifiers}.
    public static KeyPattern character(char ch, ModifierSpec modifiers) {
        return new KeyPattern(KeyTarget.logical(LogicalKey.of(ch)), KeyAction.DOWN, modifiers);
    }

    /// Matches a physical key-down event with the host primary modifier pressed.
    public static KeyPattern primary(PhysicalKey key) {
        return new KeyPattern(KeyTarget.physical(key), KeyAction.DOWN, ModifierSpec.PRIMARY);
    }

    /// Matches a physical key-down event with the host primary modifier and Shift pressed.
    public static KeyPattern primaryShift(PhysicalKey key) {
        return new KeyPattern(KeyTarget.physical(key), KeyAction.DOWN, ModifierSpec.PRIMARY_SHIFT);
    }

    /// Matches an unmodified physical key-up event.
    public static KeyPattern up(PhysicalKey key) {
        return new KeyPattern(KeyTarget.physical(key), KeyAction.UP, ModifierSpec.NONE);
    }

    /// Matches a physical key-up event with {@code modifiers}.
    public static KeyPattern up(PhysicalKey key, ModifierSpec modifiers) {
        return new KeyPattern(KeyTarget.physical(key), KeyAction.UP, modifiers);
    }

    /// Reports whether {@code event} satisfies this pattern under {@code primaryModifierMask}.
    public boolean matches(KeyEvent event, int primaryModifierMask) {
        return event.action() == action
                && modifiers.matches(event.modifiersMask(), primaryModifierMask)
                && target.matches(event, modifiers, primaryModifierMask);
    }
}
