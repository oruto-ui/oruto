package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Visual hierarchy style for tab bars such as {@link Tabs} and {@link TabsWidget}.
@NotNullByDefault
public enum TabStyle {
    /// Primary tabs with stacked icon-above-label layout when icons are present and a rounded indicator pill.
    PRIMARY,
    /// Secondary tabs with fixed `48dp` height, inline icon-and-label layout, and a flat full-segment bottom indicator.
    SECONDARY
}
