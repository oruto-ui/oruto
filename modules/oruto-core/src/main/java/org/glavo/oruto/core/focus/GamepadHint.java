package org.glavo.oruto.core.focus;

import java.util.Objects;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable contextual controller prompt pairing a {@link PromptTrigger} with a concise action label.
@NotNullByDefault
public record GamepadHint(PromptTrigger trigger, String label) {
    /// Rejects null triggers and labels.
    public GamepadHint {
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(label, "label");
    }

    /// Creates a hint bound to a semantic {@link UINavigationAction}.
    public static GamepadHint of(UINavigationAction action, String label) {
        return new GamepadHint(PromptTrigger.of(action), label);
    }

    /// Creates a hint bound to a physical {@link GamepadButton}.
    public static GamepadHint of(GamepadButton button, String label) {
        return new GamepadHint(PromptTrigger.of(button), label);
    }

    /// Creates a hint bound to an analog {@link GamepadAxis}.
    public static GamepadHint of(GamepadAxis axis, String label) {
        return new GamepadHint(PromptTrigger.of(axis), label);
    }
}
