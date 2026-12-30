package org.glavo.oruto.theme;

import org.jetbrains.annotations.NotNullByDefault;

/// Semantic role describing the intent and platform-convention placement of an action.
@NotNullByDefault
public enum ActionRole {
    /// Ordinary action with no special confirmation or dismissal semantics.
    DEFAULT,
    /// Affirmative or default confirmation action.
    PRIMARY,
    /// Non-destructive dismissal or cancellation action.
    CANCEL,
    /// Irreversible or data-loss action styled with destructive emphasis.
    DESTRUCTIVE,
    /// Alternative non-destructive action (for example, "Don't Save" or "Discard").
    SECONDARY,
    /// Commits changes without necessarily dismissing the dialog.
    APPLY,
    /// Contextual documentation or help action anchored on the leading edge.
    HELP
}
