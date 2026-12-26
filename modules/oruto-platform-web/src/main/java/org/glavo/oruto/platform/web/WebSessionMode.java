package org.glavo.oruto.platform.web;

import org.jetbrains.annotations.NotNullByDefault;

/// Ownership of the top-level browser surface.
@NotNullByDefault
@SuppressWarnings("exports")
public enum WebSessionMode {
    /// Multiple tabs share the first window.
    MIRROR_SINGLE_WINDOW,
    /// Each tab owns its own window and application session.
    PER_TAB_INDEPENDENT
}
