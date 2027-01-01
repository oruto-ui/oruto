package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable descriptor for one step inside {@link Stepper} and {@link StepperWidget}.
///
/// @param title    primary step heading
/// @param subtitle optional secondary description shown beneath the heading
/// @param state    badge and interactivity status
/// @param icon     optional custom icon overriding the default badge glyph when not {@code COMPLETE}/{@code ERROR}
/// @param content  optional body spec displayed when this step is active
@NotNullByDefault
public record StepItem(
        String title,
        @Nullable String subtitle,
        StepState state,
        @Nullable StandardIcon icon,
        @Nullable WidgetSpec content) {

    /// Validates required step fields.
    public StepItem {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(state, "state");
    }

    /// Creates an {@link StepState#INDEXED} step with a title and body content.
    public static StepItem of(String title, @Nullable WidgetSpec content) {
        return new StepItem(title, null, StepState.INDEXED, null, content);
    }

    /// Creates a step with a title, optional subtitle, state, and body content.
    public static StepItem of(String title, @Nullable String subtitle, StepState state, @Nullable WidgetSpec content) {
        return new StepItem(title, subtitle, state, null, content);
    }

    /// Returns a copy with an updated subtitle.
    public StepItem withSubtitle(@Nullable String value) {
        return new StepItem(title, value, state, icon, content);
    }

    /// Returns a copy with an updated {@link StepState}.
    public StepItem withState(StepState value) {
        return new StepItem(title, subtitle, Objects.requireNonNull(value, "value"), icon, content);
    }

    /// Returns a copy with a custom badge icon.
    public StepItem withIcon(@Nullable StandardIcon value) {
        return new StepItem(title, subtitle, state, value, content);
    }

    /// Returns a copy with updated body content.
    public StepItem withContent(@Nullable WidgetSpec value) {
        return new StepItem(title, subtitle, state, icon, value);
    }
}
