package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional native frame styling capability for rounded corners and custom border colors.
@NotNullByDefault
public interface WindowFrameStyleCapability {
    /// Requests a native window corner preference, returning whether the host accepted it.
    default boolean setCornerPreference(WindowCornerPreference preference) {
        return false;
    }

    /// Requests a native window border color (`null` restores system default, transparent hides it).
    default boolean setBorderColor(@Nullable Color color) {
        return false;
    }
}
