package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.NotNullByDefault;

/// Inheritable role distinguishing primary workspace focus from auxiliary toolbars, menus, and tool panes.
@NotNullByDefault
public enum FocusScopeRole {
    /// Inherits the effective role from the nearest ancestor defining a non-{@code INHERIT} role
    /// (defaulting to {@link #PRIMARY} at the root).
    INHERIT,
    /// Main workspace or content scope whose focused targets update {@link FocusManager#lastPrimaryFocus()}.
    PRIMARY,
    /// Auxiliary toolbar, menu bar, flyout, or tool pane that preserves {@link FocusManager#lastPrimaryFocus()}
    /// and merges missing {@link FocusedValues} from it while keyboard-focused.
    AUXILIARY
}
