package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Decision requested by a gesture recognizer.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GestureDisposition {
    /// Claim this pointer sequence.
    ACCEPTED,
    /// Withdraw from this pointer sequence.
    REJECTED
}
