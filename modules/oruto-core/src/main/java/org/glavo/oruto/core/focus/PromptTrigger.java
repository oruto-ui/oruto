package org.glavo.oruto.core.focus;

import java.util.Objects;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;

/// Identifies the semantic navigation action, raw physical button, or trigger axis shown in a {@link GamepadHint}.
@NotNullByDefault
public sealed interface PromptTrigger permits PromptTrigger.Action, PromptTrigger.Button, PromptTrigger.Axis {
    /// Semantic navigation action resolved dynamically against glyph style and confirm-button policy.
    @NotNullByDefault
    record Action(UINavigationAction action) implements PromptTrigger {
        /// Rejects null actions.
        public Action {
            Objects.requireNonNull(action, "action");
        }
    }

    /// Physical gamepad button position rendered directly for the active glyph style.
    @NotNullByDefault
    record Button(GamepadButton button) implements PromptTrigger {
        /// Rejects null buttons.
        public Button {
            Objects.requireNonNull(button, "button");
        }
    }

    /// Analog gamepad axis (such as {@link GamepadAxis#LEFT_TRIGGER} or {@link GamepadAxis#RIGHT_TRIGGER}).
    @NotNullByDefault
    record Axis(GamepadAxis axis) implements PromptTrigger {
        /// Rejects null axes.
        public Axis {
            Objects.requireNonNull(axis, "axis");
        }
    }

    /// Creates a trigger targeting a semantic navigation action.
    static PromptTrigger of(UINavigationAction action) {
        return new Action(action);
    }

    /// Creates a trigger targeting a physical gamepad button.
    static PromptTrigger of(GamepadButton button) {
        return new Button(button);
    }

    /// Creates a trigger targeting a gamepad analog axis.
    static PromptTrigger of(GamepadAxis axis) {
        return new Axis(axis);
    }
}
