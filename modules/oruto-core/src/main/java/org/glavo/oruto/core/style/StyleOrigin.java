package org.glavo.oruto.core.style;

import org.jetbrains.annotations.NotNullByDefault;

/// Origin of the winning declaration at a mounted widget.
@NotNullByDefault
public enum StyleOrigin {
    /// Key fallback value.
    DEFAULT,
    /// Resolved through an ancestor widget.
    INHERITED,
    /// Declaration supplied by the environment {@link StyleSheet#THEME}.
    THEME_SHEET,
    /// Control-provided default declaration.
    CONTROL_DEFAULT,
    /// Layer declaration ({@code theme} or {@code variant}) from a widget-local stylesheet.
    LOCAL_SHEET,
    /// Declaration targeting a specific control {@link org.glavo.oruto.core.control.PartId}.
    PART_SHEET,
    /// Direct inline declaration on a widget stylesheet or forced high-contrast override.
    INLINE_OVERRIDE,
    /// Coarse theme, local, or forced-color origin returned by {@link StyleResolver#inspect()}.
    APPLICATION
}
