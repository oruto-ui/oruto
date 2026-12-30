package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link FormFieldWidget}.
@NotNullByDefault
public final class FormField extends AbstractWidgetSpec<FormField> {
    /// Field label text.
    private final String label;
    /// Inner control specification.
    private final WidgetSpec control;
    /// Optional helper description.
    private final @Nullable String helperText;
    /// Optional error message.
    private final @Nullable String errorText;
    /// Optional required indicator.
    private final @Nullable Boolean required;

    /// Full immutable constructor.
    private FormField(
            WidgetModifiers modifiers,
            String label,
            WidgetSpec control,
            @Nullable String helperText,
            @Nullable String errorText,
            @Nullable Boolean required
    ) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.control = Objects.requireNonNull(control, "control");
        this.helperText = helperText;
        this.errorText = errorText;
        this.required = required;
    }

    /// Creates a form field labeling {@code control}.
    public static FormField of(String label, WidgetSpec control) {
        return new FormField(WidgetModifiers.EMPTY, label, control, null, null, null);
    }

    @Override
    protected FormField withModifiers(WidgetModifiers next) {
        return new FormField(next, label, control, helperText, errorText, required);
    }

    /// Returns a copy setting helper description text.
    public FormField helperText(@Nullable String text) {
        return new FormField(modifiers, label, control, text, errorText, required);
    }

    /// Returns a copy setting validation error text.
    public FormField errorText(@Nullable String text) {
        return new FormField(modifiers, label, control, helperText, text, required);
    }

    /// Returns a copy toggling the required marker.
    public FormField required(boolean required) {
        return new FormField(modifiers, label, control, helperText, errorText, required);
    }

    @Override
    protected Widget createWidget() {
        var field = FormFieldWidget.of(label, control.materialize());
        if (helperText != null) field.description(helperText);
        if (errorText != null) field.error(errorText);
        if (required != null) field.required(required);
        return field;
    }
}
