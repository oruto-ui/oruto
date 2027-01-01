package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Read-only field access and error-reporting context passed to {@link FormValidator} callbacks.
@NotNullByDefault
public final class FormValidationContext {
    /// Collected form-level cross-field errors.
    final ArrayList<String> formErrors = new ArrayList<>();
    /// Collected per-field cross-field errors keyed by field identity.
    final IdentityHashMap<FormFieldState<?>, ArrayList<String>> fieldErrors = new IdentityHashMap<>();

    /// Creates a fresh context for one cross-field validation pass.
    FormValidationContext() {}

    /// Reads the current uncommitted value of {@code field} without establishing reactive dependencies.
    public <T> T get(FormFieldState<T> field) {
        Objects.requireNonNull(field, "field");
        return field.value().peek();
    }

    /// Records a form-level validation error message.
    public void addFormError(String message) {
        Objects.requireNonNull(message, "message");
        if (!message.isBlank()) formErrors.add(message);
    }

    /// Records a cross-field validation error attributed to {@code field}.
    public void addFieldError(FormFieldState<?> field, String message) {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(message, "message");
        if (!message.isBlank()) {
            fieldErrors.computeIfAbsent(field, _ -> new ArrayList<>(1)).add(message);
        }
    }
}
