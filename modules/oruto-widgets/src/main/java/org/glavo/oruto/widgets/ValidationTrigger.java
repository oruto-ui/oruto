package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls when a {@link FormFieldState} executes its validators during user interaction.
@NotNullByDefault
public enum ValidationTrigger {
    /// Validates reactively on every value change.
    ON_CHANGE,
    /// Validates once the field has been touched or blurred, and on explicit submit/validate calls.
    ON_BLUR,
    /// Validates only on explicit {@link FormState#validateSync()}, {@link FormState#validateAsync()}, or commit.
    ON_SUBMIT
}
