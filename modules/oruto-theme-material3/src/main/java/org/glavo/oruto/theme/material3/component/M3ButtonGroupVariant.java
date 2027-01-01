package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Layout and corner morphing style for {@link M3ButtonGroup}.
@NotNullByDefault
public enum M3ButtonGroupVariant {
    /// Separate pill buttons (`8dp` gap, `12dp` at `L`/`XL`) with Expressive inline press expansion.
    STANDARD,
    /// Tightly connected strip (`2dp` gap) where selected items morph all four corners to full pill.
    CONNECTED
}
