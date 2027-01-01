package org.glavo.oruto.widgets;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Action context supplied to a custom {@link Stepper} footer controls builder.
///
/// @param stepIndex  zero-based index of the active step
/// @param stepCount  total number of steps
/// @param isFirst    whether {@code stepIndex == 0}
/// @param isLast     whether {@code stepIndex == stepCount - 1}
/// @param onContinue advances to the next enabled step
/// @param onBack     returns to the previous enabled step
@NotNullByDefault
public record StepControlsContext(
        int stepIndex,
        int stepCount,
        boolean isFirst,
        boolean isLast,
        Runnable onContinue,
        Runnable onBack) {

    /// Validates non-null callbacks.
    public StepControlsContext {
        Objects.requireNonNull(onContinue, "onContinue");
        Objects.requireNonNull(onBack, "onBack");
    }
}
