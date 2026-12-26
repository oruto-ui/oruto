package org.glavo.oruto.core.layout;

import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Physical coordinate of a line's alignment reference.
@SuppressWarnings("exports")
@NotNullByDefault
public enum BaselineKind {
    /// Distance from the top.
    ALPHABETIC,
    /// Distance from the left.
    CENTRAL;

    /// Returns the baseline shared by adjacent runs in this writing mode.
    public static BaselineKind defaultFor(WritingMode mode) {
        return mode.isVertical() ? CENTRAL : ALPHABETIC;
    }
}
