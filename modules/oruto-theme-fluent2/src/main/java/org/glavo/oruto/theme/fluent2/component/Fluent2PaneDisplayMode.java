package org.glavo.oruto.theme.fluent2.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Pane presentation mode for {@link Fluent2NavigationViewWidget}.
@NotNullByDefault
public enum Fluent2PaneDisplayMode {
    /// Responsive mode classifying strictly from outer container width (`>= 1008` left, `641..1007` compact, `<= 640` minimal).
    AUTO,
    /// Expanded left navigation pane with optional collapse to compact icon rail.
    LEFT,
    /// Compact icon-only left rail that expands as an overlay pane when toggled.
    LEFT_COMPACT,
    /// Collapsed minimal header bar whose hamburger trigger opens a modal overlay drawer.
    LEFT_MINIMAL,
    /// Horizontal top navigation bar with overflow menu and bottom Accent indicator pill.
    TOP
}
