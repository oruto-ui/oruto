package org.glavo.oruto.core.environment;

import org.jetbrains.annotations.NotNullByDefault;

/// Reason explaining why widget content should be visually redacted or replaced with placeholders.
@NotNullByDefault
public enum RedactionReason {
    /// Renders content as layout-preserving loading skeleton placeholders.
    PLACEHOLDER,
    /// Masks widgets marked sensitive for unfocused windows, screen sharing, or mirroring observers.
    PRIVACY
}
