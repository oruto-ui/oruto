package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Permitted approximations when no matching face or variable axis exists.
@SuppressWarnings("exports")
@NotNullByDefault
public enum FontSynthesis {
    NONE, WEIGHT, STYLE, ALL;

    /// Whether a regular face can be emboldened.
    public boolean allowsWeight() { return this == WEIGHT || this == ALL; }

    /// Whether an upright face can be slanted.
    public boolean allowsStyle() { return this == STYLE || this == ALL; }
}
