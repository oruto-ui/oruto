package cloud.oruto.core.semantics;

import org.jetbrains.annotations.NotNullByDefault;

/// Independent state and disclosure flags.
@SuppressWarnings("exports")
@NotNullByDefault
public enum SemanticFlag {
    /// Interaction is allowed.
    ENABLED,
    /// May accept focus.
    FOCUSABLE,
    /// Currently holds focus.
    FOCUSED,
    /// Password content must not be exposed.
    PASSWORD,
    /// Sensitive content must not be exposed.
    SENSITIVE,
    /// Blocks input to underlying targets.
    MODAL,
    /// Value cannot be changed.
    READ_ONLY;

    /// Bit in a node's flags.
    public int mask() {
        return 1 << ordinal();
    }
}
