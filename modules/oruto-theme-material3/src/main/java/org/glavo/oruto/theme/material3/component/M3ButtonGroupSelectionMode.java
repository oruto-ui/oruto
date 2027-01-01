package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Selection cardinality for {@link M3ButtonGroup}.
@NotNullByDefault
public enum M3ButtonGroupSelectionMode {
    /// Stateless action buttons invoking the action callback on activation.
    NONE,
    /// Mutually exclusive selection (`SemanticRole.RADIO_GROUP`).
    SINGLE,
    /// Independent multi-selection (`SemanticRole.GROUP`).
    MULTI
}
