package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Destination item layout policy for {@link M3NavigationBar} and {@link M3NavigationBarWidget}.
@NotNullByDefault
public enum M3NavigationBarItemLayout {
    /// Classic stacked icon-above-label layout (`64x32dp` pill, or `56x32dp` in Expressive mode).
    VERTICAL,
    /// Material 3 Expressive horizontal icon-beside-label layout inside a `40dp`-tall pill.
    HORIZONTAL,
    /// Switches to {@link #HORIZONTAL} when Expressive motion is enabled and bar width is `>= 600dp`.
    AUTO_RESPONSIVE
}
