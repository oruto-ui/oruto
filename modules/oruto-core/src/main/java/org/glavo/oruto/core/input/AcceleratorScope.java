package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Activation scope for a widget-attached {@link KeyboardAccelerator}.
@NotNullByDefault
public enum AcceleratorScope {
    /// Fires anywhere in the window unless blocked by a modal barrier or text-entry conflict.
    WINDOW,
    /// Fires only when keyboard focus lies inside the owning widget's subtree.
    FOCUS_SUBTREE
}
