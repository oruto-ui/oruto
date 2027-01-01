package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Lifecycle validation state of a {@link FormFieldState}.
@NotNullByDefault
public enum FieldValidationStatus {
    /// No validation errors are active and no asynchronous validation is pending.
    VALID,
    /// One or more synchronous, cross-field, or asynchronous validation errors are active.
    INVALID,
    /// Synchronous checks passed and an asynchronous check is debouncing or in flight.
    PENDING
}
