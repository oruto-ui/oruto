package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Visibility state of the platform software keyboard or floating input pane.
@NotNullByDefault
public enum InputPaneState {
    /// Input pane is hidden and does not occlude the surface.
    CLOSED,
    /// Input pane is visible and may occlude part of the surface.
    OPEN
}
