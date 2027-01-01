package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Cross-field form validator attaching errors to the form summary or targeted {@link FormFieldState}s.
@FunctionalInterface
@NotNullByDefault
public interface FormValidator {
    /// Evaluates cross-field invariants against {@code context}.
    void validate(FormValidationContext context);
}
