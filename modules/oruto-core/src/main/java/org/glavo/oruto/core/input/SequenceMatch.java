package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Result of matching a sequence of key-down events against a {@link KeyboardAccelerator}.
@NotNullByDefault
public enum SequenceMatch {
    /// The entered key sequence cannot match this accelerator.
    NO_MATCH,
    /// Every entered key matches the leading prefix, and more steps remain.
    PARTIAL_MATCH,
    /// Every step in the accelerator matched completely.
    EXACT_MATCH
}
