package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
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
    /// Optional trailing accessory specification.
    private final @Nullable WidgetSpec trailing;
    /// Optional static helper description.
    private final @Nullable String helperText;
    /// Optional reactive helper description.
    private final @Nullable ReadableSignal<String> descriptionSignal;
    /// Optional static error message.
    private final @Nullable String errorText;
    /// Optional reactive error message.
    private final @Nullable ReadableSignal<@Nullable String> errorSignal;
    /// Optional required indicator.
    private final @Nullable Boolean required;
    /// Whether validation errors render via non-layout-shifting {@link ValidationAdorner}.
    private final boolean adornerErrors;
    /// Optional bound {@link FormFieldState} wiring {@code firstError()} and blur-to-touch tracking.
    private final @Nullable FormFieldState<?> fieldState;

    /// Full immutable constructor.
    private FormField(
            WidgetModifiers modifiers,
            String label,
            WidgetSpec control,
            @Nullable WidgetSpec trailing,
            @Nullable String helperText,
            @Nullable ReadableSignal<String> descriptionSignal,
            @Nullable String errorText,
            @Nullable ReadableSignal<@Nullable String> errorSignal,
            @Nullable Boolean required,
            boolean adornerErrors,
            @Nullable FormFieldState<?> fieldState
    ) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.control = Objects.requireNonNull(control, "control");
        this.trailing = trailing;
        this.helperText = helperText;
        this.descriptionSignal = descriptionSignal;
        this.errorText = errorText;
        this.errorSignal = errorSignal;
        this.required = required;
        this.adornerErrors = adornerErrors;
        this.fieldState = fieldState;
    }

    /// Creates a form field labeling {@code control}.
    public static FormField of(String label, WidgetSpec control) {
        return new FormField(WidgetModifiers.EMPTY, label, control, null, null, null, null, null, null, false, null);
    }

    /// Creates a form field bound to {@code state}, auto-wiring {@code state.firstError()} and blur-to-touch tracking.
    public static FormField of(String label, FormFieldState<?> state, WidgetSpec control) {
        Objects.requireNonNull(state, "state");
        return new FormField(WidgetModifiers.EMPTY, label, control, null, null, null, null,
                state.firstError(), null, false, state);
    }

    @Override
    protected FormField withModifiers(WidgetModifiers next) {
        return new FormField(next, label, control, trailing, helperText, descriptionSignal,
                errorText, errorSignal, required, adornerErrors, fieldState);
    }

    /// Returns a copy setting an optional trailing accessory next to the label.
    public FormField trailing(@Nullable WidgetSpec trailing) {
        return new FormField(modifiers, label, control, trailing, helperText, descriptionSignal,
                errorText, errorSignal, required, adornerErrors, fieldState);
    }

    /// Returns a copy setting helper description text.
    public FormField helperText(@Nullable String text) {
        return new FormField(modifiers, label, control, trailing, text, null, errorText, errorSignal,
                required, adornerErrors, fieldState);
    }

    /// Returns a copy setting helper description text.
    public FormField description(@Nullable String text) {
        return helperText(text);
    }

    /// Returns a copy binding a reactive helper description source.
    public FormField description(ReadableSignal<String> text) {
        return new FormField(modifiers, label, control, trailing, null, Objects.requireNonNull(text, "text"),
                errorText, errorSignal, required, adornerErrors, fieldState);
    }

    /// Returns a copy setting validation error text.
    public FormField errorText(@Nullable String text) {
        return new FormField(modifiers, label, control, trailing, helperText, descriptionSignal,
                text, null, required, adornerErrors, fieldState);
    }

    /// Returns a copy setting validation error text.
    public FormField error(@Nullable String text) {
        return errorText(text);
    }

    /// Returns a copy binding a reactive validation error signal.
    public FormField error(ReadableSignal<@Nullable String> message) {
        return new FormField(modifiers, label, control, trailing, helperText, descriptionSignal,
                null, Objects.requireNonNull(message, "message"), required, adornerErrors, fieldState);
    }

    /// Returns a copy toggling the required marker.
    public FormField required(boolean required) {
        return new FormField(modifiers, label, control, trailing, helperText, descriptionSignal,
                errorText, errorSignal, required, adornerErrors, fieldState);
    }

    /// Returns a copy toggling non-layout-shifting overlay validation adorners.
    public FormField adornerErrors(boolean adornerErrors) {
        return new FormField(modifiers, label, control, trailing, helperText, descriptionSignal,
                errorText, errorSignal, required, adornerErrors, fieldState);
    }

    @Override
    protected Widget createWidget() {
        Widget builtControl = control.materialize();
        if (fieldState != null) {
            Widget target = builtControl instanceof FormInputContainer c ? c.formInputTarget() : builtControl;
            target.onBlur(_ -> fieldState.markTouched());
        }
        var field = FormFieldWidget.of(label, builtControl);
        if (trailing != null) field.trailing(trailing.materialize());
        if (descriptionSignal != null) field.description(descriptionSignal::get);
        else if (helperText != null) field.description(helperText);
        if (errorSignal != null) field.error(errorSignal);
        else if (errorText != null) field.error(errorText);
        if (required != null) field.required(required);
        if (adornerErrors) field.adornerErrors(true);
        return field;
    }
}
