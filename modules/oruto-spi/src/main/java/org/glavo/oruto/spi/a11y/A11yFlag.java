package org.glavo.oruto.spi.a11y;

import org.jetbrains.annotations.NotNullByDefault;

/// Independent state and disclosure flags.
@SuppressWarnings("exports")
@NotNullByDefault
public enum A11yFlag {
    /// Interaction is permitted.
    ENABLED,
    /// Can receive keyboard focus.
    FOCUSABLE,
    /// Currently owns keyboard focus.
    FOCUSED,
    /// Secure entry with no disclosed value.
    PASSWORD,
    /// Value withheld from clients.
    SENSITIVE,
    /// Blocks underlying elements.
    MODAL,
    /// Does not accept value edits.
    READ_ONLY,
    /// Checked option.
    CHECKED,
    /// Partially checked option.
    MIXED,
    /// Selected collection member.
    SELECTED,
    /// Associated popup is visible.
    EXPANDED;

    /// Bit in the snapshot flags.
    public int mask() {
        return 1 << ordinal();
    }
}
