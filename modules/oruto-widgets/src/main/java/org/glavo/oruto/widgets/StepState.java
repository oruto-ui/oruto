package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Visual and interactive completion status for an individual step in {@link Stepper} / {@link StepperWidget}.
@NotNullByDefault
public enum StepState {
    /// Displays the 1-based numeric step index.
    INDEXED,
    /// Highlights the step as actively being edited with an accent badge.
    EDITING,
    /// Marks the step finished with a checkmark indicator.
    COMPLETE,
    /// Marks the step with an error/validation indicator.
    ERROR,
    /// Renders the step muted and prevents selection/jumping.
    DISABLED
}
