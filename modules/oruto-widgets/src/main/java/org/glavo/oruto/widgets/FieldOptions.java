package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared immutable bindings and presentation options for specialized single-line fields.
@NotNullByDefault
record FieldOptions(String initial, @Nullable TextInputController controller, @Nullable ReadableSignal<String> source,
                    @Nullable Consumer<String> change, @Nullable Runnable submit, @Nullable String placeholder,
                    @Nullable ControlSize size, boolean readOnly, @Nullable ReadableBooleanSignal invalid) {
    /// Seeds an independently editable value.
    static FieldOptions of(String initial) {
        return new FieldOptions(Objects.requireNonNull(initial), null, null, null, null, null, null, false, null);
    }

    /// Keeps the controller authoritative while allowing an additional edit listener.
    static FieldOptions of(TextInputController controller) {
        return new FieldOptions("", Objects.requireNonNull(controller), null, null, null, null, null, false, null);
    }

    /// Sends committed edits to the supplied sink.
    static FieldOptions controlled(ReadableSignal<String> source, Consumer<String> change) {
        return new FieldOptions("", null, Objects.requireNonNull(source), Objects.requireNonNull(change),
                null, null, null, false, null);
    }

    /// Replaces the empty-state prompt.
    FieldOptions placeholder(@Nullable String value) {
        return new FieldOptions(initial, controller, source, change, submit, value, size, readOnly, invalid);
    }

    /// Replaces the density.
    FieldOptions size(ControlSize value) {
        return new FieldOptions(initial, controller, source, change, submit, placeholder,
                Objects.requireNonNull(value), readOnly, invalid);
    }

    /// Changes the editing policy.
    FieldOptions readOnly(boolean value) {
        return new FieldOptions(initial, controller, source, change, submit, placeholder, size, value, invalid);
    }

    /// Binds the validation state.
    FieldOptions invalid(ReadableBooleanSignal signal) {
        return new FieldOptions(initial, controller, source, change, submit, placeholder, size, readOnly,
                Objects.requireNonNull(signal));
    }

    /// Replaces the change listener.
    FieldOptions onChange(Consumer<String> listener) {
        return new FieldOptions(initial, controller, source, Objects.requireNonNull(listener), submit,
                placeholder, size, readOnly, invalid);
    }

    /// Replaces the submit action.
    FieldOptions onSubmit(Runnable action) {
        return new FieldOptions(initial, controller, source, change, Objects.requireNonNull(action),
                placeholder, size, readOnly, invalid);
    }

    /// Creates the field with exactly one authoritative value source.
    <W extends TextFieldWidget> W create(Function<String, W> local,
                                          BiFunction<ReadableSignal<String>, Consumer<String>, W> controlled) {
        W field;
        if (controller != null) {
            field = controlled.apply(controller.textSignal(), controller::acceptEdit);
            controller.attach(field);
        } else if (source != null) {
            field = controlled.apply(source, Objects.requireNonNull(change));
        } else {
            field = local.apply(initial);
        }
        if (source == null && change != null) field.onChange(change);
        if (submit != null) field.onSubmit(submit);
        if (placeholder != null) field.placeholder(placeholder);
        if (size != null) field.size(size);
        if (readOnly) field.readOnly(true);
        if (invalid != null) field.invalid(invalid);
        return field;
    }
}
