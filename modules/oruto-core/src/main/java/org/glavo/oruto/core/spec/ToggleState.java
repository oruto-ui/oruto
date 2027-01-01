package org.glavo.oruto.core.spec;

import org.jetbrains.annotations.NotNullByDefault;

/// Tri-state toggle value consumed by {@link WidgetDirectives#triStateToggleable}.
@NotNullByDefault
public enum ToggleState {
    /// Unchecked or off.
    OFF,
    /// Checked or on.
    ON,
    /// Partially checked or indeterminate.
    INDETERMINATE
}
