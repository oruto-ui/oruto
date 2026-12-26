package org.glavo.oruto.core.input;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A physical key with an exact modifier mask.
@SuppressWarnings("exports")
@NotNullByDefault
public record KeyStroke(PhysicalKey key, int modifiersMask) {
    /// Requires a physical key.
    public KeyStroke {
        Objects.requireNonNull(key);
    }

    /// Tests the position and modifiers independently of printable text.
    public boolean matches(KeyEvent event) {
        return event.physicalKey() == key && event.modifiersMask() == modifiersMask;
    }
}
