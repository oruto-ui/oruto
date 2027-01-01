package org.glavo.oruto.theme.fluent2.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Outcome reported when a {@link Fluent2ContentDialogWidget} closes.
@NotNullByDefault
public enum Fluent2ContentDialogResult {
    /// Dismissed via Close button, Escape, or programmatic cancel.
    NONE,
    /// Accepted via the primary action button.
    PRIMARY,
    /// Accepted via the secondary action button.
    SECONDARY
}
