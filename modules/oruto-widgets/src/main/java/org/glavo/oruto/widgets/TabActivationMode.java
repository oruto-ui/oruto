package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// How keyboard focus changes the selected tab.
@NotNullByDefault
@SuppressWarnings("exports")
public enum TabActivationMode {
    /// Select the focused tab immediately.
    AUTOMATIC,
    /// Select only after explicit confirmation.
    MANUAL
}
