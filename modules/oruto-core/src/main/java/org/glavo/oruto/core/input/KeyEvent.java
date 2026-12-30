package org.glavo.oruto.core.input;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Physical keyboard transition paired with layout-dependent logical keys, AltGr flag, and optional text.
@NotNullByDefault
public record KeyEvent(
        KeyAction action,
        PhysicalKey physicalKey,
        @Nullable LogicalKey logicalKey,
        @Nullable LogicalKey shiftedLogicalKey,
        boolean altGraph,
        @Nullable String text,
        int modifiersMask,
        long timestampNanos
) {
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

    /// Preserves existing 5-argument callers without explicit logical keys or AltGr metadata.
    public KeyEvent(KeyAction action, PhysicalKey physicalKey, @Nullable String text,
                    int modifiersMask, long timestampNanos) {
        this(action, physicalKey, null, null, false, text, modifiersMask, timestampNanos);
    }

    /// Returns the W3C keyboard zone derived from {@link #physicalKey()}.
    public KeyLocation location() {
        return physicalKey.location();
    }
}
