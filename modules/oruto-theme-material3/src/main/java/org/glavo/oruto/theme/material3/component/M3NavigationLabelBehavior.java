package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Label visibility policies for Material Design 3 navigation rail and bar destinations.
@NotNullByDefault
public enum M3NavigationLabelBehavior {
    /// Always show labels beneath icons.
    ALL,
    /// Show labels only for the active destination.
    SELECTED,
    /// Hide all destination labels.
    NONE
}
