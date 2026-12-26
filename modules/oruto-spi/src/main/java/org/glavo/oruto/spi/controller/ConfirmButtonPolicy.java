package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Selects which face button confirms and which cancels.
@NotNullByDefault
@SuppressWarnings("exports")
public enum ConfirmButtonPolicy {
    /// Lower face button confirms and right cancels.
    SOUTH_CONFIRM,
    /// Right face button confirms and lower cancels.
    EAST_CONFIRM
}
