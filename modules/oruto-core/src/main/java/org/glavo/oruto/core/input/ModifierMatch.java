package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Three-state requirement for a keyboard modifier bit during pattern matching.
@NotNullByDefault
public enum ModifierMatch {
    /// The modifier must be pressed.
    DOWN,
    /// The modifier must not be pressed.
    UP,
    /// The modifier state is ignored.
    ANY;

    /// Evaluates this requirement against a single resolved modifier flag.
    public boolean matches(boolean pressed) {
        return switch (this) {
            case DOWN -> pressed;
            case UP -> !pressed;
            case ANY -> true;
        };
    }
}
