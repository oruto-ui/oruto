package org.glavo.oruto.core.input;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Physical keyboard transition with optional printable text.
@SuppressWarnings("exports")
@NotNullByDefault
public record KeyEvent(KeyAction action, PhysicalKey physicalKey, @Nullable String text,
                       int modifiersMask, long timestampNanos) {
    /// Shift modifier.
    public static final int SHIFT = 1;
    /// Control modifier.
    public static final int CTRL = 2;
    /// Alternate modifier.
    public static final int ALT = 4;
    /// Platform command modifier.
    public static final int META = 8;

    /// Requires a transition and a physical key.
    public KeyEvent {
        Objects.requireNonNull(action);
        Objects.requireNonNull(physicalKey);
    }
}
