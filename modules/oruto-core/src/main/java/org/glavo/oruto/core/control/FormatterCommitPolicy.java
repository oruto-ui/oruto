package org.glavo.oruto.core.control;

import org.jetbrains.annotations.NotNullByDefault;

/// Synchronization policy determining when typed values update during interactive editing.
@NotNullByDefault
public enum FormatterCommitPolicy {
    /// Updates the typed value only on Enter submit or focus loss (reverting invalid drafts on blur).
    ON_COMMIT_OR_BLUR,
    /// Updates the typed value immediately whenever text parses cleanly and validates as {@code ACCEPTABLE},
    /// while deferring canonical reformatting until submit or blur.
    LIVE_WHEN_VALID
}
