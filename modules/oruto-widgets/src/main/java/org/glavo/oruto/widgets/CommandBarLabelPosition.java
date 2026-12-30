package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Label layout mode for primary commands inside a {@link CommandBarWidget}.
@NotNullByDefault
public enum CommandBarLabelPosition {
    /// Displays the command label inline beside its icon.
    BESIDE,
    /// Displays the command label beneath its icon.
    BOTTOM,
    /// Icon-only compact mode with tooltip fallback including any accelerator.
    COLLAPSED
}
