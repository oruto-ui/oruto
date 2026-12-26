package org.glavo.oruto.widgets;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Stable option value, accessible label and interaction policy.
@SuppressWarnings("exports")
@NotNullByDefault
public record RadioOption<T>(T value, String label, boolean disabled) {
    /// Null is reserved for the absence of selection.
    public RadioOption {
        Objects.requireNonNull(value);
        Objects.requireNonNull(label);
    }

    /// Creates an enabled choice.
    public RadioOption(T value, String label) {
        this(value, label, false);
    }
}
