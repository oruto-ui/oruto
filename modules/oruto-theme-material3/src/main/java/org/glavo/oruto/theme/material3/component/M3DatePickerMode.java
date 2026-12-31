package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Presentation mode for {@link M3DatePickerWidget}.
@NotNullByDefault
public enum M3DatePickerMode {
    /// Modal `28dp` elevated dialog with header, mode toggle, and `Cancel`/`OK` actions.
    MODAL,
    /// Outlined {@link M3TextFieldWidget} trigger with anchored `16dp` calendar popover.
    DOCKED,
    /// Embedded inline calendar/input card without a modal scrim.
    INLINE
}
