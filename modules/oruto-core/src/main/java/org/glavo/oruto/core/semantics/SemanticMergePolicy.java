package org.glavo.oruto.core.semantics;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls how a widget aggregates or isolates descendant semantic nodes in the merged tree.
@NotNullByDefault
public enum SemanticMergePolicy {
    /// Neither merges descendants nor clears its subtree.
    NONE,
    /// Merges non-boundary descendants into this node while preserving interactive/focusable children.
    MERGE_DESCENDANTS,
    /// Suppresses all descendant semantic nodes and prevents upward leakage of labels, flags, or actions.
    CLEAR_AND_SET
}
