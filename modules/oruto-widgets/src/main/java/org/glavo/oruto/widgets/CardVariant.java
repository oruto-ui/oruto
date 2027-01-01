package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Visual surface treatment variants for design-system-neutral {@link Card} and {@link CardWidget}.
@NotNullByDefault
public enum CardVariant {
    /// Raised surface with soft elevation shadow.
    ELEVATED,
    /// Tonal filled surface without outer border.
    FILLED,
    /// Neutral surface framed by a crisp hairline border.
    OUTLINED
}
